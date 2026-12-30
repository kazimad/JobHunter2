package com.jobhunter2.app.analysis

import androidx.lifecycle.viewModelScope
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.Change
import com.jobhunter2.api.CvMatch
import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.api.ApiResult
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.applications.moveTo
import com.jobhunter2.app.applications.today
import com.jobhunter2.app.di.Network
import com.jobhunter2.app.mvi.MviViewModel
import com.jobhunter2.app.outbox.OUTGOING_TEXT_LENGTH
import com.jobhunter2.app.storage.ApplicationRepository
import com.jobhunter2.app.storage.OpenApplication
import com.jobhunter2.app.storage.withoutCvQuotes
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

data class AnalysisState(
    /** The last analysis, also from the last visit. It stays on the screen when the next request fails. */
    val vacancy: Vacancy? = null,
    val failure: ApiFailure? = null,
    /** The last request failed, and the phone has no network. */
    val isOffline: Boolean = false,
    /** The analysis takes more than two minutes. */
    val isLate: Boolean = false,
    /** The server is asked to do what the user wants. */
    val isBusy: Boolean = false,
    /** The criteria are new, and the server has not sent the new verdict yet (spec 004, FR-10). */
    val isOutdated: Boolean = false,
    val isDeleted: Boolean = false,
    /** The row of the list. It is there without a network too, and it has the changes that are not sent yet. */
    val summary: ApplicationSummary? = null,
    /** The app has not reminded of the next step yet. */
    val isReminderAhead: Boolean = false,
    /** While it is here, the user can take the quick decision back (FR-12). */
    val decision: Decision? = null,
    /** With the quotes from the CV. They are never saved (spec 006, FR-35), so it is null until the server answers. */
    val loadedMatch: CvMatch? = null,
    /** The comparison could not start, or nobody knows how it goes on. */
    val matchFailure: ApiFailure? = null,
) {
    val application: Application? get() = summary?.application

    /** The quotes are good only for the answers that are on the phone now. */
    val hasCvQuotes: Boolean
        get() =
            loadedMatch?.requirements != null &&
                loadedMatch.withoutCvQuotes().requirements == vacancy?.cvMatch?.requirements

    val cvMatch: CvMatch?
        get() = vacancy?.cvMatch?.run { if (hasCvQuotes) copy(requirements = loadedMatch?.requirements) else this }

    /** After a change of the CV there is no comparison, and without a network there are no quotes. The server has both. */
    val waitsForSkills: Boolean
        get() =
            vacancy?.status == VacancyStatus.DONE &&
                (vacancy.cvMatch == null || (vacancy.cvMatch?.requirements != null && !hasCvQuotes))
}

/** One of the two big buttons made [status] out of [old]. */
data class Decision(
    val old: Application,
    val status: ApplicationStatus,
)

sealed interface AnalysisIntent {
    data object Shown : AnalysisIntent

    data object Hidden : AnalysisIntent

    /** Another text for the same vacancy. */
    data class Replace(
        val text: String,
    ) : AnalysisIntent

    /** The same text or the same page once more. */
    data object Repeat : AnalysisIntent

    /** Starts the comparison with the CV, also for the second time. */
    data object Compare : AnalysisIntent

    data object Delete : AnalysisIntent

    /** One of the two big buttons. */
    data class Decide(
        val status: ApplicationStatus,
    ) : AnalysisIntent

    data object Undo : AnalysisIntent

    /** The offer to take the decision back is over. */
    data object KeepDecision : AnalysisIntent

    data class ChangeStatus(
        val status: ApplicationStatus,
    ) : AnalysisIntent

    /** Null removes the date. */
    data class ChangeStep(
        val date: LocalDate?,
    ) : AnalysisIntent

    data class ChangeNote(
        val text: String,
    ) : AnalysisIntent
}

/**
 * Shows what the server decided and what the user decided. Everything comes from the database of the phone, except the quotes from
 * the CV. The server is asked while the analysis or the comparison runs and the screen is visible (spec 003, FR-7).
 */
@AssistedInject
class AnalysisViewModel internal constructor(
    @Assisted private val id: String,
    private val api: JobHunterApi,
    private val applications: ApplicationRepository,
    private val network: Network,
    private val time: TimeSource = TimeSource.Monotonic,
    private val clock: Clock = Clock.System,
) : MviViewModel<AnalysisState, AnalysisIntent>(AnalysisState()) {
    val state: StateFlow<AnalysisState> = states

    @AssistedFactory
    internal fun interface Factory {
        fun create(id: String): AnalysisViewModel
    }

    private var started = time.markNow()
    private var isShown = false
    private var polling: Job? = null

    init {
        viewModelScope.launch {
            applications.watch(id).collect { saved ->
                setState {
                    copy(
                        summary = saved?.summary,
                        vacancy = saved?.vacancy,
                        isOutdated = saved?.hasOldVerdict == true,
                        isReminderAhead = saved?.isReminderAhead == true,
                    )
                }
            }
        }
    }

    override fun onIntent(intent: AnalysisIntent) {
        when (intent) {
            AnalysisIntent.Shown -> {
                isShown = true
                setState { copy(failure = null, matchFailure = null) }
                poll()
            }
            AnalysisIntent.Hidden -> {
                isShown = false
                polling?.cancel()
            }
            is AnalysisIntent.Replace -> act { replaceText(intent.text) }
            AnalysisIntent.Repeat -> act { repeat() }
            AnalysisIntent.Compare -> compare()
            AnalysisIntent.Delete -> {
                if (state.value.isBusy) return
                polling?.cancel()
                applications.delete(id)
                setState { copy(isDeleted = true) }
            }
            is AnalysisIntent.Decide -> {
                val old = state.value.application ?: return
                changeStatus(intent.status)
                setState { copy(decision = Decision(old, intent.status)) }
            }
            AnalysisIntent.Undo -> {
                val old =
                    state.value.decision
                        ?.old ?: return
                change(ApplicationPatch(status = old.status, nextStepOn = Change.To(old.nextStepOn)))
            }
            AnalysisIntent.KeepDecision -> setState { copy(decision = null) }
            is AnalysisIntent.ChangeStatus -> changeStatus(intent.status)
            is AnalysisIntent.ChangeStep -> change(ApplicationPatch(nextStepOn = Change.To(intent.date)))
            is AnalysisIntent.ChangeNote ->
                change(ApplicationPatch(note = Change.To(intent.text.trim().ifEmpty { null })))
        }
    }

    private fun changeStatus(status: ApplicationStatus) {
        val old = state.value.application ?: return
        if (status != old.status) change(old.moveTo(status, clock.today()))
    }

    private fun change(patch: ApplicationPatch) {
        applications.change(id, patch.copy(changedAt = clock.now()))
        setState { copy(decision = null) }
    }

    /** One action at a time. */
    private fun act(action: suspend () -> ApiFailure?) {
        if (state.value.isBusy) return
        polling?.cancel()
        setState { copy(isBusy = true, failure = null) }
        viewModelScope.launch {
            val failure = action()
            setState { copy(failure = failure, isBusy = false) }
            // Without an answer nobody knows if the server has done it.
            if (failure == null || failure == ApiFailure.ServerSilent) poll()
        }
    }

    private fun compare() {
        if (state.value.isBusy) return
        polling?.cancel()
        setState { copy(isBusy = true, matchFailure = null) }
        viewModelScope.launch {
            val failure = api.compareWithCv(id)
            started = time.markNow()
            if (failure == null) applications.comparisonStarted(id)
            setState { copy(isBusy = false, matchFailure = failure) }
            // After a failure too: the CV can be gone, or only the answer is lost.
            poll()
        }
    }

    private suspend fun replaceText(text: String): ApiFailure? {
        // The server would refuse it without reading, and the answer could be lost (spec 002, FR-1).
        if (text.length > OUTGOING_TEXT_LENGTH) return ApiFailure.TextTooLong
        return startedAgain(api.replaceText(id, text))
    }

    private suspend fun repeat(): ApiFailure? {
        val vacancy = state.value.vacancy ?: return null
        val text = vacancy.text
        val link = vacancy.sourceUrl
        return when {
            vacancy.status == VacancyStatus.FAILED && text != null -> replaceText(text)
            // The server finds the same vacancy by its link and loads the page again (spec 002, FR-17).
            link != null -> startedAgain(api.createVacancy(link, Uuid.random(), api.session()))
            else -> null
        }
    }

    /** The old result is out of date from now on. */
    private suspend fun startedAgain(result: ApiResult<*>): ApiFailure? {
        if (result is ApiResult.Failed) {
            if (result.failure == ApiFailure.NotFound) applications.gone(id)
            return result.failure
        }
        started = time.markNow()
        applications.startedAgain(id)
        setState { copy(isLate = false) }
        return null
    }

    private fun poll() {
        polling?.cancel()
        if (!isShown || state.value.isBusy || state.value.isDeleted) return
        polling =
            viewModelScope.launch {
                do {
                    // Not from the state: the database can be slower than an answer.
                    val saved = applications.watch(id).first()
                    val result = applications.load(id)
                    setState { after(result, saved) }
                    val isChanging =
                        when (result) {
                            is ApiResult.Ok ->
                                result.value.status == VacancyStatus.PROCESSING || result.value.isBeingCompared
                            // The server can come back. The other failures stay until the user does something.
                            is ApiResult.Failed ->
                                result.failure == ApiFailure.ServerSilent &&
                                    state.value.let {
                                        result.failure == it.failure ||
                                            result.failure == it.matchFailure ||
                                            it.waitsForSkills
                                    }
                        }
                    if (isChanging) delay(if (started.elapsedNow() < 1.minutes) 2.seconds else 10.seconds)
                } while (isChanging)
            }
    }

    /** The [result] itself is in the database already. [saved] was there before the request. */
    private fun AnalysisState.after(result: ApiResult<Vacancy>, saved: OpenApplication?): AnalysisState {
        val old = saved?.vacancy?.takeIf { it.status != VacancyStatus.PROCESSING }
        return when (result) {
            is ApiResult.Ok -> {
                val answer = result.value.withoutCvQuotes()
                copy(
                    // The same answer after a failed action: the server did not do it, and the user has to know.
                    failure = failure.takeIf { it == ApiFailure.ServerSilent && answer == old },
                    isOffline = false,
                    isLate = isLate(),
                    loadedMatch = result.value.cvMatch,
                    matchFailure = matchFailure.takeIf { !answer.isBeingCompared && answer.cvMatch == old?.cvMatch },
                )
            }
            is ApiResult.Failed ->
                when (result.failure) {
                    // The result does not get old without a network, only with new criteria.
                    ApiFailure.ServerSilent if old != null && !saved.hasOldVerdict ->
                        // But a comparison goes on without the phone.
                        if (old.isBeingCompared) copy(matchFailure = result.failure) else this
                    else ->
                        copy(
                            failure = result.failure,
                            isOffline = !network.isOnline(),
                            isLate = isLate(),
                            matchFailure = if (old?.isBeingCompared == true) result.failure else matchFailure,
                        )
                }
        }
    }

    /** The comparison with the CV runs. */
    private val Vacancy.isBeingCompared get() = cvMatch?.status == MatchStatus.PROCESSING

    /** The other results do not depend on the criteria. */
    private val OpenApplication.hasOldVerdict get() = isOutdated == true && vacancy?.status == VacancyStatus.DONE

    private fun isLate() = started.elapsedNow() >= 2.minutes
}

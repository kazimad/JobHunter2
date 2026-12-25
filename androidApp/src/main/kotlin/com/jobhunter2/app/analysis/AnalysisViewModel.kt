package com.jobhunter2.app.analysis

import androidx.lifecycle.viewModelScope
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.api.ApiResult
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.mvi.MviViewModel
import com.jobhunter2.app.outbox.OUTGOING_TEXT_LENGTH
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

data class AnalysisState(
    /** The last answer. It stays on the screen when the next request fails. */
    val vacancy: Vacancy? = null,
    val failure: ApiFailure? = null,
    /** The analysis takes more than two minutes. */
    val isLate: Boolean = false,
    /** The server is asked to do what the user wants. */
    val isBusy: Boolean = false,
    /** The criteria are new, and the server has not sent the new verdict yet (spec 004, FR-10). */
    val isOutdated: Boolean = false,
    val isDeleted: Boolean = false,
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

    data object Delete : AnalysisIntent
}

/** Shows what the server decided. Asks it while the analysis runs and the screen is visible (spec 003, FR-7). */
class AnalysisViewModel(
    private val id: String,
    private val api: JobHunterApi,
    /** Another number means that the user saved the criteria. */
    private val criteriaVersion: StateFlow<Int> = MutableStateFlow(0),
    private val time: TimeSource = TimeSource.Monotonic,
) : MviViewModel<AnalysisState, AnalysisIntent>(AnalysisState()) {
    private var started = time.markNow()
    private var isShown = false
    private var polling: Job? = null

    /** The criteria that the verdict on the screen is about. */
    private var shownVersion = criteriaVersion.value

    override fun onIntent(intent: AnalysisIntent) {
        when (intent) {
            AnalysisIntent.Shown -> {
                isShown = true
                val isOutdated = shownVersion != criteriaVersion.value
                setState { copy(failure = null, isOutdated = isOutdated && vacancy?.status == VacancyStatus.DONE) }
                poll()
            }
            AnalysisIntent.Hidden -> {
                isShown = false
                polling?.cancel()
            }
            is AnalysisIntent.Replace -> act { replaceText(intent.text) }
            AnalysisIntent.Repeat -> act { repeat() }
            AnalysisIntent.Delete ->
                act {
                    api.deleteVacancy(id).also {
                        if (it ==
                            null
                        ) {
                            setState { copy(isDeleted = true) }
                        }
                    }
                }
        }
    }

    /** One action at a time. */
    private fun act(action: suspend () -> ApiFailure?) {
        if (state.value.isBusy) return
        polling?.cancel()
        setState { copy(isBusy = true, failure = null) }
        viewModelScope.launch {
            val failure = action()
            setState {
                copy(vacancy = vacancy.takeIf { failure != ApiFailure.NotFound }, failure = failure, isBusy = false)
            }
            // Without an answer nobody knows if the server has done it.
            if (failure == null || failure == ApiFailure.ServerSilent) poll()
        }
    }

    private suspend fun replaceText(text: String): ApiFailure? {
        // The server would refuse it without reading, and the answer could be lost (spec 002, FR-1).
        if (text.length > OUTGOING_TEXT_LENGTH) return ApiFailure.TextTooLong
        return startedAgain(text, api.replaceText(id, text))
    }

    private suspend fun repeat(): ApiFailure? {
        val vacancy = state.value.vacancy ?: return null
        val text = vacancy.text
        val link = vacancy.sourceUrl
        return when {
            vacancy.status == VacancyStatus.FAILED && text != null -> replaceText(text)
            // The server finds the same vacancy by its link and loads the page again (spec 002, FR-17).
            link != null -> startedAgain(text = null, api.createVacancy(link, UUID.randomUUID()))
            else -> null
        }
    }

    /** The old result is out of date from now on. */
    private fun startedAgain(text: String?, result: ApiResult<*>): ApiFailure? {
        if (result is ApiResult.Failed) return result.failure
        started = time.markNow()
        setState {
            copy(
                vacancy =
                    Vacancy(
                        id = id,
                        status = VacancyStatus.PROCESSING,
                        text = text,
                        sourceUrl = vacancy?.sourceUrl,
                        application = vacancy?.application,
                    ),
                isLate = false,
            )
        }
        return null
    }

    private fun poll() {
        polling?.cancel()
        if (!isShown || state.value.isBusy || state.value.isDeleted) return
        polling =
            viewModelScope.launch {
                do {
                    val version = criteriaVersion.value
                    val result = api.vacancy(id)
                    if (result is ApiResult.Ok) shownVersion = version
                    setState { after(result) }
                    val isChanging =
                        when (result) {
                            is ApiResult.Ok -> result.value.status == VacancyStatus.PROCESSING
                            // The server can come back. The other failures stay until the user does something.
                            is ApiResult.Failed ->
                                result.failure == ApiFailure.ServerSilent &&
                                    state.value.failure == ApiFailure.ServerSilent
                        }
                    if (isChanging) delay(if (started.elapsedNow() < 1.minutes) 2.seconds else 10.seconds)
                } while (isChanging)
            }
    }

    private fun AnalysisState.after(result: ApiResult<Vacancy>): AnalysisState =
        when (result) {
            is ApiResult.Ok ->
                copy(
                    vacancy = result.value,
                    // The same answer after a failed action: the server did not do it, and the user has to know.
                    failure = failure.takeIf { it == ApiFailure.ServerSilent && isFinished && result.value == vacancy },
                    isLate = isLate(),
                    isOutdated = false,
                )
            is ApiResult.Failed ->
                when (result.failure) {
                    // The result does not get old without a network.
                    ApiFailure.ServerSilent if isFinished && !isOutdated -> this
                    ApiFailure.NotFound -> copy(vacancy = null, failure = result.failure)
                    else -> copy(failure = result.failure, isLate = isLate())
                }
        }

    private val AnalysisState.isFinished get() = vacancy != null && vacancy.status != VacancyStatus.PROCESSING

    private fun isLate() = started.elapsedNow() >= 2.minutes
}

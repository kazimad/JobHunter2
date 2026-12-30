package com.jobhunter2.app.presentation.applications

import androidx.lifecycle.viewModelScope
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.domain.applications.today
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.presentation.mvi.MviViewModel
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

data class ApplicationsState(
    /** Null while the phone reads its database. */
    val sections: List<Section>? = null,
    val today: LocalDate,
    /** When the server sent the list the last time. */
    val refreshedAt: Instant? = null,
    /** The last request failed, so the list can be old. */
    val failure: ApiFailure? = null,
    /** The user asked for a fresh list and waits for it. */
    val isRefreshing: Boolean = false,
)

sealed interface ApplicationsIntent {
    data object Shown : ApplicationsIntent

    data object Hidden : ApplicationsIntent

    data object Refresh : ApplicationsIntent
}

/** The list is in the database of the phone, the server only refreshes it (spec 003, FR-25 and FR-27). */
@Inject
class ApplicationsViewModel internal constructor(
    private val applications: ApplicationRepository,
    private val outbox: Outbox,
    private val clock: Clock = Clock.System,
) : MviViewModel<ApplicationsState, ApplicationsIntent>(ApplicationsState(today = clock.today())) {
    val state: StateFlow<ApplicationsState> = states
    private val today = MutableStateFlow(state.value.today)
    private var polling: Job? = null

    init {
        viewModelScope.launch {
            combine(applications.all, outbox.unsent, applications.refreshedAt, today) { saved, unsent, time, today ->
                Triple(sections(saved, unsent, today), today, time)
            }.collect { (sections, today, time) ->
                setState { copy(sections = sections, today = today, refreshedAt = time) }
            }
        }
    }

    override fun onIntent(intent: ApplicationsIntent) {
        when (intent) {
            ApplicationsIntent.Shown -> {
                // The app can stay open for days.
                today.value = clock.today()
                poll()
            }
            ApplicationsIntent.Hidden -> polling?.cancel()
            ApplicationsIntent.Refresh -> {
                if (state.value.isRefreshing) return
                setState { copy(isRefreshing = true) }
                sendWaiting()
                viewModelScope.launch {
                    refresh()
                    setState { copy(isRefreshing = false) }
                }
            }
        }
    }

    private fun poll() {
        polling?.cancel()
        polling =
            viewModelScope.launch {
                refresh()
                while (true) {
                    delay(5.seconds)
                    if (state.value.isChanging) refresh()
                }
            }
    }

    private suspend fun refresh() {
        val wasSilent = state.value.failure == ApiFailure.ServerSilent
        val failure = applications.refresh()
        setState { copy(failure = failure) }
        if (wasSilent && failure == null) sendWaiting()
    }

    /** The server answers, so nobody has to wait for the next try of the system. That one can be hours away. */
    private fun sendWaiting() {
        applications.resume()
        outbox.resume()
    }

    /** The server works on something, or it can come back. Everything else stays until the user does something. */
    private val ApplicationsState.isChanging: Boolean
        get() =
            failure == ApiFailure.ServerSilent ||
                failure == null &&
                sections.orEmpty().any { section ->
                    section.rows.any {
                        it is ListRow.Saved && it.summary.vacancy.status == VacancyStatus.PROCESSING
                    }
                }
}

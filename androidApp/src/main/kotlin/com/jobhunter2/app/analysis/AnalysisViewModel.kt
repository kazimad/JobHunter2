package com.jobhunter2.app.analysis

import androidx.lifecycle.viewModelScope
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.api.ApiResult
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.mvi.MviViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

data class AnalysisState(
    /** The last answer. It stays on the screen when the next request fails. */
    val vacancy: Vacancy? = null,
    val failure: ApiFailure? = null,
    /** The analysis takes more than two minutes. */
    val isLate: Boolean = false,
)

sealed interface AnalysisIntent {
    data object Shown : AnalysisIntent

    data object Hidden : AnalysisIntent
}

/** Asks the server while the analysis runs and the screen is visible (spec 003, FR-7). */
class AnalysisViewModel(
    private val id: String,
    private val api: JobHunterApi,
    time: TimeSource = TimeSource.Monotonic,
) : MviViewModel<AnalysisState, AnalysisIntent>(AnalysisState()) {
    private val opened = time.markNow()
    private var polling: Job? = null

    override fun onIntent(intent: AnalysisIntent) {
        when (intent) {
            AnalysisIntent.Shown -> {
                polling?.cancel()
                polling = viewModelScope.launch { poll() }
            }
            AnalysisIntent.Hidden -> polling?.cancel()
        }
    }

    private suspend fun poll() {
        while (!isFinished(state.value.vacancy)) {
            val result = api.vacancy(id)
            setState {
                when (result) {
                    is ApiResult.Ok -> copy(vacancy = result.value, failure = null, isLate = isLate())
                    is ApiResult.Failed -> copy(failure = result.failure, isLate = isLate())
                }
            }
            // The server can come back. The other failures stay the same until the user does something.
            if (result is ApiResult.Failed && result.failure != ApiFailure.ServerSilent) return
            if (!isFinished(state.value.vacancy)) delay(if (opened.elapsedNow() < 1.minutes) 2.seconds else 10.seconds)
        }
    }

    private fun isLate() = opened.elapsedNow() >= 2.minutes

    private fun isFinished(vacancy: Vacancy?) = vacancy != null && vacancy.status != VacancyStatus.PROCESSING
}

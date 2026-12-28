package com.jobhunter2.app.profile

import androidx.lifecycle.viewModelScope
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.api.ProfileUpdate
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.api.ApiResult
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.mvi.MviViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CriteriaState(
    /** The server has said what it has. Until then there is no form: the user would fill in what is already there. */
    val isLoaded: Boolean = false,
    val isBusy: Boolean = false,
    /** What the server has. Null before the first time. */
    val saved: Criteria? = null,
    /** How many vacancies have another verdict after the last save. */
    val changedVerdicts: Int? = null,
    val failure: ApiFailure? = null,
    /** The first criteria are saved, there is nothing more to do here. */
    val isDone: Boolean = false,
)

sealed interface CriteriaIntent {
    /** The screen is visible, or the user tries again. */
    data object Load : CriteriaIntent

    /** The form is not the saved one any more, so the last answer is not about it. */
    data object Edit : CriteriaIntent

    data class Save(
        val criteria: Criteria,
    ) : CriteriaIntent
}

/** The criteria are only on the server (spec 004, FR-11): next to a verdict of the server there can be no other criteria. */
class CriteriaViewModel internal constructor(
    private val api: JobHunterApi,
    private val onSaved: suspend () -> Unit,
) : MviViewModel<CriteriaState, CriteriaIntent>(CriteriaState()) {
    val state: StateFlow<CriteriaState> = states

    override fun onIntent(intent: CriteriaIntent) {
        if (state.value.isBusy) return
        when (intent) {
            CriteriaIntent.Load ->
                // The user can come back with a new session. Any other failure stays: the form is still not saved.
                if (state.value.isLoaded) {
                    setState { copy(failure = failure?.takeUnless { it.needsSignIn }) }
                } else {
                    load()
                }
            CriteriaIntent.Edit -> setState { copy(changedVerdicts = null) }
            is CriteriaIntent.Save -> save(intent.criteria)
        }
    }

    private fun load() {
        setState { copy(isBusy = true, failure = null) }
        viewModelScope.launch {
            val result = api.profile()
            setState {
                when (result) {
                    is ApiResult.Ok -> copy(isLoaded = true, isBusy = false, saved = result.value?.criteria)
                    is ApiResult.Failed -> copy(isBusy = false, failure = result.failure)
                }
            }
        }
    }

    private fun save(criteria: Criteria) {
        setState { copy(isBusy = true, changedVerdicts = null, failure = null) }
        viewModelScope.launch {
            val result =
                // The user can leave the screen, and the server still gets the criteria.
                withContext(NonCancellable) {
                    api.saveProfile(ProfileUpdate(criteria = criteria)).also { if (it is ApiResult.Ok) onSaved() }
                }
            setState {
                when (result) {
                    is ApiResult.Ok ->
                        copy(
                            isBusy = false,
                            isDone = saved == null,
                            saved = result.value.criteria,
                            changedVerdicts = result.value.changedVerdicts ?: 0,
                        )
                    is ApiResult.Failed -> copy(isBusy = false, failure = result.failure)
                }
            }
        }
    }
}

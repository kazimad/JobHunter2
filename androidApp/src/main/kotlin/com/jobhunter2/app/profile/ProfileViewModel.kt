package com.jobhunter2.app.profile

import androidx.lifecycle.viewModelScope
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.api.ApiResult
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.connection.TokenStore
import com.jobhunter2.app.connection.tokenEnding
import com.jobhunter2.app.mvi.MviViewModel
import com.jobhunter2.app.profile.ProfileState.Deletion
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

data class ProfileState(
    val connection: Connection = Connection.Unknown,
    /** Null until the server answers. */
    val saved: Saved? = null,
    val failure: ApiFailure? = null,
    /** All vacancies on the phone, also the ones that wait for the network. */
    val vacancies: Int = 0,
    /** Null until the user wants to delete everything. */
    val deletion: Deletion? = null,
) {
    sealed interface Connection {
        /** The phone still reads the token. */
        data object Unknown : Connection

        data object None : Connection

        data class Token(
            val ending: String,
        ) : Connection
    }

    /** What the server has. The text of the CV is not needed here. */
    data class Saved(
        val criteria: Criteria?,
        val hasCv: Boolean,
    )

    /** Spec 004, FR-22 and FR-23. */
    sealed interface Deletion {
        /** [failure] is why the last try has deleted nothing on the phone. */
        data class Asking(
            val failure: ApiFailure? = null,
        ) : Deletion

        data object Running : Deletion

        data object Done : Deletion
    }
}

sealed interface ProfileIntent {
    data object Shown : ProfileIntent

    /** Opens the question. Nothing is deleted without an answer. */
    data object AskToDelete : ProfileIntent

    data object KeepEverything : ProfileIntent

    data object DeleteEverything : ProfileIntent
}

class ProfileViewModel(
    private val api: JobHunterApi,
    tokens: TokenStore,
    vacancies: Flow<Int>,
    /** Null means that nothing is left, neither on the server nor here. */
    private val deleteEverything: suspend () -> ApiFailure?,
) : MviViewModel<ProfileState, ProfileIntent>(ProfileState()) {
    private var loading: Job? = null

    init {
        viewModelScope.launch {
            tokens.token.collect { token ->
                val connection =
                    token?.let { ProfileState.Connection.Token(tokenEnding(it)) } ?: ProfileState.Connection.None
                setState {
                    // With a new token the old news makes no sense.
                    val isNew = connection is ProfileState.Connection.Token && deletion == Deletion.Done
                    copy(connection = connection, deletion = deletion.takeUnless { isNew })
                }
            }
        }
        viewModelScope.launch { vacancies.collect { setState { copy(vacancies = it) } } }
    }

    override fun onIntent(intent: ProfileIntent) {
        when (intent) {
            ProfileIntent.Shown -> load()
            ProfileIntent.AskToDelete -> setState { copy(deletion = Deletion.Asking()) }
            ProfileIntent.KeepEverything ->
                setState { copy(deletion = deletion.takeUnless { it is Deletion.Asking }) }
            ProfileIntent.DeleteEverything -> if (state.value.deletion is Deletion.Asking) delete()
        }
    }

    private fun delete() {
        setState { copy(deletion = Deletion.Running) }
        viewModelScope.launch {
            val failure = deleteEverything()
            if (failure == null) {
                // An answer that is on its way would show the old profile.
                loading?.cancel()
                setState { copy(saved = null, failure = null, deletion = Deletion.Done) }
            } else {
                setState { copy(deletion = Deletion.Asking(failure)) }
            }
        }
    }

    /** The profile can change on the other screens, so every time the screen opens it asks again. */
    private fun load() {
        loading?.cancel()
        loading =
            viewModelScope.launch {
                val result = api.profile()
                setState {
                    when (result) {
                        is ApiResult.Ok -> {
                            val saved = ProfileState.Saved(result.value?.criteria, hasCv = result.value?.cv != null)
                            copy(saved = saved, failure = null)
                        }
                        is ApiResult.Failed ->
                            when (result.failure) {
                                // The screen says it without an error.
                                ApiFailure.NotConnected -> copy(saved = null, failure = null)
                                // What the user has seen a minute ago is still true.
                                ApiFailure.ServerSilent if saved != null -> this
                                else -> copy(failure = result.failure)
                            }
                    }
                }
            }
    }
}

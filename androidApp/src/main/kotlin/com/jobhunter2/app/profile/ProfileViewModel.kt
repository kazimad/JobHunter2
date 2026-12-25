package com.jobhunter2.app.profile

import androidx.lifecycle.viewModelScope
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.api.ApiResult
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.connection.TokenStore
import com.jobhunter2.app.connection.tokenEnding
import com.jobhunter2.app.mvi.MviViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class ProfileState(
    val connection: Connection = Connection.Unknown,
    /** Null until the server answers. */
    val saved: Saved? = null,
    val failure: ApiFailure? = null,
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
}

sealed interface ProfileIntent {
    data object Shown : ProfileIntent
}

class ProfileViewModel(
    private val api: JobHunterApi,
    tokens: TokenStore,
) : MviViewModel<ProfileState, ProfileIntent>(ProfileState()) {
    private var loading: Job? = null

    init {
        viewModelScope.launch {
            tokens.token.collect { token ->
                val connection =
                    token?.let { ProfileState.Connection.Token(tokenEnding(it)) } ?: ProfileState.Connection.None
                setState { copy(connection = connection) }
            }
        }
    }

    /** The profile can change on the other screens, so every time the screen opens it asks again. */
    override fun onIntent(intent: ProfileIntent) {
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

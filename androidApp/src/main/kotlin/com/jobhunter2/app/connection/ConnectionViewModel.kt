package com.jobhunter2.app.connection

import androidx.lifecycle.viewModelScope
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.mvi.MviViewModel
import kotlinx.coroutines.launch

data class ConnectionState(
    val isChecking: Boolean = false,
    val answer: ConnectionAnswer? = null,
)

/** The three answers of spec 004, FR-18. */
sealed interface ConnectionAnswer {
    data class Connected(
        val tokenEnding: String,
    ) : ConnectionAnswer

    data object WrongToken : ConnectionAnswer

    data object ServerSilent : ConnectionAnswer
}

sealed interface ConnectionIntent {
    data object Edit : ConnectionIntent

    /** Not a data class: its text would show the token. */
    class Connect(
        val token: String,
    ) : ConnectionIntent
}

class ConnectionViewModel(
    private val api: JobHunterApi,
    private val tokens: TokenStore,
    /** What waits for a token can go now (spec 004, FR-20 and FR-21). */
    private val onConnected: () -> Unit,
) : MviViewModel<ConnectionState, ConnectionIntent>(ConnectionState()) {
    override fun onIntent(intent: ConnectionIntent) {
        when (intent) {
            ConnectionIntent.Edit -> setState { copy(answer = null) }
            is ConnectionIntent.Connect -> if (!state.value.isChecking) connect(intent.token.trim())
        }
    }

    /** Only a token that the server accepted is saved, so a mistake does not destroy the one that works. */
    private fun connect(token: String) {
        setState { ConnectionState(isChecking = true) }
        viewModelScope.launch {
            val answer =
                when (api.check(token)) {
                    null -> {
                        tokens.save(token)
                        onConnected()
                        ConnectionAnswer.Connected(tokenEnding(token))
                    }
                    ApiFailure.WrongToken -> ConnectionAnswer.WrongToken
                    else -> ConnectionAnswer.ServerSilent
                }
            setState { ConnectionState(answer = answer) }
        }
    }
}

/** All that a screen may show of a token (spec 004, FR-19). */
fun tokenEnding(token: String): String = token.takeLast(4)

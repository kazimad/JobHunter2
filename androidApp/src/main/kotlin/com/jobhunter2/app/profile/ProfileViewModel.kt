package com.jobhunter2.app.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jobhunter2.app.connection.TokenStore
import com.jobhunter2.app.connection.tokenEnding
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class ProfileState(
    val isLoading: Boolean = false,
    /** Null when there is no token. */
    val tokenEnding: String? = null,
)

/** Only shows, so there are no intents yet. The criteria and the CV come with T28. */
class ProfileViewModel(
    tokens: TokenStore,
) : ViewModel() {
    val state: StateFlow<ProfileState> =
        tokens.token
            .map { ProfileState(tokenEnding = it?.let(::tokenEnding)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileState(isLoading = true))
}

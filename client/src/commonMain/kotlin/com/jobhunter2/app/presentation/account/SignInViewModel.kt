package com.jobhunter2.app.presentation.account

import androidx.lifecycle.viewModelScope
import com.jobhunter2.api.SignedIn
import com.jobhunter2.app.domain.account.Account
import com.jobhunter2.app.domain.account.SignInAnswer
import com.jobhunter2.app.domain.account.SignInFailure
import com.jobhunter2.app.domain.account.Unsent
import com.jobhunter2.app.presentation.mvi.MviViewModel
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class SignInState(
    val isBusy: Boolean = false,
    val failure: SignInFailure? = null,
    /** Another person has signed in, and this will be lost if they stay. */
    val unsent: Unsent? = null,
    val entered: SignInAnswer.Entered? = null,
)

sealed interface SignInIntent {
    /** Opens the window of Google. */
    data object SignIn : SignInIntent

    /** Yes, delete what the other person has not sent. */
    data object Enter : SignInIntent

    data object Refuse : SignInIntent
}

@Inject
class SignInViewModel internal constructor(
    private val account: Account,
) : MviViewModel<SignInState, SignInIntent>(SignInState()) {
    val state: StateFlow<SignInState> = states

    /** Waits for the decision of the user. It is not in the state: a state can get into a log. */
    private var waiting: SignedIn? = null

    override fun onIntent(intent: SignInIntent) {
        if (state.value.isBusy) return
        when (intent) {
            SignInIntent.SignIn -> act { account.signIn() }
            SignInIntent.Enter -> waiting?.let { act { account.enter(it) } }
            SignInIntent.Refuse ->
                waiting?.let {
                    act {
                        account.refuse(it)
                        SignInAnswer.Closed
                    }
                }
        }
    }

    private fun act(action: suspend () -> SignInAnswer) {
        waiting = null
        setState { SignInState(isBusy = true) }
        viewModelScope.launch {
            val answer = action()
            waiting = (answer as? SignInAnswer.Doubt)?.signedIn
            setState {
                when (answer) {
                    is SignInAnswer.Entered -> SignInState(entered = answer)
                    is SignInAnswer.Doubt -> SignInState(unsent = answer.unsent)
                    is SignInAnswer.Failed -> SignInState(failure = answer.reason)
                    SignInAnswer.Closed -> SignInState()
                }
            }
        }
    }
}

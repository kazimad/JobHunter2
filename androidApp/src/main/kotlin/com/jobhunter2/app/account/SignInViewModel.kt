package com.jobhunter2.app.account

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.jobhunter2.api.SignedIn
import com.jobhunter2.app.mvi.MviViewModel
import kotlinx.coroutines.launch

data class SignInState(
    val isBusy: Boolean = false,
    val failure: SignInFailure? = null,
    /** Another person has signed in, and this will be lost if they stay. */
    val unsent: Unsent? = null,
    val entered: SignInAnswer.Entered? = null,
)

sealed interface SignInIntent {
    /** The window of Google opens above [activity]. */
    class SignIn(
        val activity: Context,
    ) : SignInIntent

    /** Yes, delete what the other person has not sent. */
    data object Enter : SignInIntent

    data object Refuse : SignInIntent
}

class SignInViewModel(
    private val account: Account,
) : MviViewModel<SignInState, SignInIntent>(SignInState()) {
    /** Waits for the decision of the user. It is not in the state: a state can get into a log. */
    private var waiting: SignedIn? = null

    override fun onIntent(intent: SignInIntent) {
        if (state.value.isBusy) return
        when (intent) {
            is SignInIntent.SignIn -> act { account.signIn(intent.activity) }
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

package com.jobhunter2.app.presentation.profile

import androidx.lifecycle.viewModelScope
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.app.domain.account.Account
import com.jobhunter2.app.domain.account.DataDeletion
import com.jobhunter2.app.domain.account.Unsent
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult
import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.profile.ProfileRepository
import com.jobhunter2.app.presentation.mvi.MviViewModel
import com.jobhunter2.app.presentation.profile.ProfileState.Deletion
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

data class ProfileState(
    /** Null while the phone reads the session. */
    val isSignedIn: Boolean? = null,
    /** Null until the server answers. */
    val saved: Saved? = null,
    val failure: ApiFailure? = null,
    /** The user signs out, and this would be lost. */
    val unsent: Unsent? = null,
    /** Nothing of the user is on the phone any more. */
    val isSignedOut: Boolean = false,
    /** All vacancies on the phone, also the ones that wait for the network. */
    val vacancies: Int = 0,
    /** Null until the user wants to delete everything. */
    val deletion: Deletion? = null,
) {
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

    /** Asks first when something is not sent yet (spec 005, FR-15). */
    data object SignOut : ProfileIntent

    data object LoseUnsent : ProfileIntent

    data object KeepUnsent : ProfileIntent

    /** Opens the question. Nothing is deleted without an answer. */
    data object AskToDelete : ProfileIntent

    data object KeepEverything : ProfileIntent

    data object DeleteEverything : ProfileIntent
}

@Inject
class ProfileViewModel internal constructor(
    private val profiles: ProfileRepository,
    private val account: Account,
    applications: ApplicationRepository,
    outbox: Outbox,
    private val deletion: DataDeletion,
) : MviViewModel<ProfileState, ProfileIntent>(ProfileState()) {
    val state: StateFlow<ProfileState> = states
    private var loading: Job? = null

    init {
        viewModelScope.launch {
            account.isSignedIn.collect { isSignedIn ->
                // After a new sign-in the old news makes no sense.
                setState {
                    copy(isSignedIn = isSignedIn, deletion = deletion.takeUnless { isSignedIn && it == Deletion.Done })
                }
            }
        }
        viewModelScope.launch {
            // What another person has saved must not stay here, not even without a network.
            account.owner.drop(1).collect {
                setState { copy(saved = null) }
                load()
            }
        }
        viewModelScope.launch {
            combine(applications.all, outbox.unsent) { saved, unsent -> saved.size + unsent.size }
                .collect { setState { copy(vacancies = it) } }
        }
    }

    override fun onIntent(intent: ProfileIntent) {
        when (intent) {
            ProfileIntent.Shown -> load()
            ProfileIntent.SignOut ->
                viewModelScope.launch {
                    val unsent = account.unsent()
                    if (unsent.isEmpty) signOut() else setState { copy(unsent = unsent) }
                }
            ProfileIntent.LoseUnsent -> viewModelScope.launch { signOut() }
            ProfileIntent.KeepUnsent -> setState { copy(unsent = null) }
            ProfileIntent.AskToDelete -> setState { copy(deletion = Deletion.Asking()) }
            ProfileIntent.KeepEverything ->
                setState { copy(deletion = deletion.takeUnless { it is Deletion.Asking }) }
            ProfileIntent.DeleteEverything -> if (state.value.deletion is Deletion.Asking) delete()
        }
    }

    private suspend fun signOut() {
        loading?.cancel()
        account.signOut()
        setState { ProfileState(isSignedIn = false, isSignedOut = true) }
    }

    private fun delete() {
        setState { copy(deletion = Deletion.Running) }
        viewModelScope.launch {
            val failure = deletion.deleteEverything()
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
                val result = profiles.profile()
                setState {
                    when (result) {
                        is ApiResult.Ok -> {
                            val saved = ProfileState.Saved(result.value?.criteria, hasCv = result.value?.cv != null)
                            copy(saved = saved, failure = null)
                        }
                        is ApiResult.Failed ->
                            when (result.failure) {
                                // The screen says it without an error.
                                ApiFailure.SignedOut -> copy(saved = null, failure = null)
                                // What the user has seen a minute ago is still true.
                                ApiFailure.ServerSilent if saved != null -> this
                                else -> copy(failure = result.failure)
                            }
                    }
                }
            }
    }
}

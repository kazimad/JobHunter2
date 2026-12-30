package com.jobhunter2.app.domain.account

import com.jobhunter2.api.SignedIn
import com.jobhunter2.app.domain.AppResume
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult
import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.profile.ProfileRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What only this phone has: vacancies in the queue and changes that the server does not know (spec 005, FR-15). */
data class Unsent(
    val vacancies: Int,
    val changes: Int,
) {
    val isEmpty get() = vacancies == 0 && changes == 0
}

/** Why there is no sign-in (FR-7). A closed window of Google is not here: the user knows it. */
enum class SignInFailure { NO_GOOGLE_ACCOUNT, NOT_INVITED, NO_ANSWER, REJECTED, TOO_MANY_ATTEMPTS }

sealed interface SignInAnswer {
    data class Entered(
        /** The next step of the first start (spec 004, FR-4). */
        val needsCriteria: Boolean,
    ) : SignInAnswer

    /** Another person has data here that the server does not have. The user decides, see [Account.enter] and [Account.refuse]. */
    class Doubt(
        val signedIn: SignedIn,
        val unsent: Unsent,
    ) : SignInAnswer

    data class Failed(
        val reason: SignInFailure,
    ) : SignInAnswer

    data object Closed : SignInAnswer
}

/** Who uses the app on this phone (spec 005). The server decides who may come in, the phone only keeps the data of people apart. */
@Inject
@SingleIn(AppScope::class)
class Account(
    private val sessions: SessionStore,
    private val server: SignInServer,
    private val profiles: ProfileRepository,
    private val google: GoogleAccounts,
    private val outbox: Outbox,
    private val applications: ApplicationRepository,
    private val scope: CoroutineScope,
    /** What waits for a session can go now. */
    private val resume: AppResume,
) {
    /** The server can have closed the session already, only its answer says that. */
    val isSignedIn: Flow<Boolean> = sessions.session.map { it != null }.distinctUntilChanged()

    /** Whose data are on the phone. When it changes, no screen may show what it had. */
    val owner: Flow<String?> = sessions.owner

    suspend fun unsent() = Unsent(outbox.unsent.first().size, applications.unsentChanges())

    suspend fun signIn(): SignInAnswer {
        val nonce =
            when (val result = server.signInNonce()) {
                is ApiResult.Ok -> result.value.nonce
                is ApiResult.Failed -> return failed(result.failure)
            }
        val idToken =
            when (val answer = google.ask(nonce)) {
                is GoogleAnswer.Token -> answer.idToken
                GoogleAnswer.Closed -> return SignInAnswer.Closed
                GoogleAnswer.NoAccount -> return SignInAnswer.Failed(SignInFailure.NO_GOOGLE_ACCOUNT)
                GoogleAnswer.NoAnswer -> return SignInAnswer.Failed(SignInFailure.NO_ANSWER)
            }
        val signedIn =
            when (val result = server.signIn(idToken)) {
                is ApiResult.Ok -> result.value
                is ApiResult.Failed -> {
                    if (result.failure == ApiFailure.NotInvited) google.forget()
                    return failed(result.failure)
                }
            }
        val unsent = unsent()
        return if (isOther(signedIn) && !unsent.isEmpty) SignInAnswer.Doubt(signedIn, unsent) else enter(signedIn)
    }

    /** What another person left on the phone is deleted before the first request of the new one (FR-17). */
    suspend fun enter(signedIn: SignedIn): SignInAnswer {
        withContext(NonCancellable) {
            if (isOther(signedIn)) deleteData()
            sessions.save(signedIn.session, signedIn.accountId)
            resume.resume()
        }
        val profile = profiles.profile()
        // Any failure means that nobody knows. A form over criteria that are there would be wrong.
        return SignInAnswer.Entered(profile is ApiResult.Ok && profile.value?.criteria == null)
    }

    /** The user keeps the data on the phone, so nobody comes in. */
    suspend fun refuse(signedIn: SignedIn) {
        google.forget()
        scope.launch { server.signOut(signedIn.session) }
    }

    /** Works without a network: then the session on the server ends on its own (FR-16). */
    suspend fun signOut() {
        val session = sessions.session.first()
        withContext(NonCancellable) { clearPhone() }
        if (session != null) scope.launch { server.signOut(session) }
    }

    /** After it the app is as new. The next sign-in offers all accounts of Google. */
    suspend fun clearPhone() {
        deleteData()
        scope.launch { google.forget() }
    }

    /**
     * The order is important. Without a session no new request starts, and an answer that comes later finds nothing to change. The owner
     * goes last: if the app dies in the middle, the phone still knows whose data are left.
     */
    private suspend fun deleteData() {
        sessions.deleteSession()
        applications.forgetEverything()
        sessions.clear()
    }

    private suspend fun isOther(signedIn: SignedIn): Boolean {
        val owner = sessions.owner.first()
        return owner != null && owner != signedIn.accountId
    }

    private fun failed(failure: ApiFailure) =
        SignInAnswer.Failed(
            when (failure) {
                ApiFailure.NotInvited -> SignInFailure.NOT_INVITED
                ApiFailure.TooManyAttempts -> SignInFailure.TOO_MANY_ATTEMPTS
                ApiFailure.ServerSilent -> SignInFailure.NO_ANSWER
                else -> SignInFailure.REJECTED
            },
        )
}

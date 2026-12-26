package com.jobhunter2.app.account

import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.jobhunter2.app.BuildConfig

/** The window where the user chooses a Google account (spec 005, FR-1). An emulator has none, so tests have their own. */
interface GoogleAccounts {
    /** Google puts [nonce] into its token. The window opens above [activity]. */
    suspend fun ask(activity: Context, nonce: String): GoogleAnswer

    /** The next window offers all accounts again. */
    suspend fun forget()
}

sealed interface GoogleAnswer {
    /** Not a data class: its text would show the token (NFR-2). */
    class Token(
        val idToken: String,
    ) : GoogleAnswer

    /** The user closed the window. */
    data object Closed : GoogleAnswer

    data object NoAccount : GoogleAnswer

    data object NoAnswer : GoogleAnswer
}

/** [clientId] is the number of our server in Google Cloud. It is not a secret. */
class PhoneGoogleAccounts(
    private val context: Context,
    private val clientId: String,
) : GoogleAccounts {
    private val credentials by lazy { CredentialManager.create(context) }

    override suspend fun ask(activity: Context, nonce: String): GoogleAnswer {
        if (clientId.isEmpty()) return noAnswer("The app was built without googleClientId, see docs/DEVELOPMENT.md")
        val option = GetSignInWithGoogleOption.Builder(clientId).setNonce(nonce).build()
        return try {
            val credential =
                credentials
                    .getCredential(activity, GetCredentialRequest.Builder().addCredentialOption(option).build())
                    .credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                GoogleAnswer.Token(GoogleIdTokenCredential.createFrom(credential.data).idToken)
            } else {
                noAnswer("Unknown credential")
            }
        } catch (error: GetCredentialCancellationException) {
            // A wrong setup in Google Cloud can look the same as a closed window.
            log(error.toString())
            GoogleAnswer.Closed
        } catch (_: NoCredentialException) {
            GoogleAnswer.NoAccount
        } catch (error: GetCredentialException) {
            noAnswer(error.toString())
        } catch (_: GoogleIdTokenParsingException) {
            noAnswer("The token cannot be read")
        }
    }

    override suspend fun forget() {
        try {
            credentials.clearCredentialState(ClearCredentialStateRequest())
        } catch (error: ClearCredentialException) {
            log(error.toString())
        }
    }

    private fun noAnswer(reason: String): GoogleAnswer {
        log(reason)
        return GoogleAnswer.NoAnswer
    }

    /** Only for the developer: nobody checked what Google writes into its errors. */
    private fun log(reason: String) {
        if (BuildConfig.DEBUG) Log.w("SignIn", reason)
    }
}

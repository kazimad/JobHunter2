package com.jobhunter2.app.account

import android.content.ContextWrapper
import com.jobhunter2.app.FakeApplicationDao
import com.jobhunter2.app.FakeGoogleAccounts
import com.jobhunter2.app.FakeOutgoingDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.FakeSessionStore
import com.jobhunter2.app.PROFILE
import com.jobhunter2.app.appScope
import com.jobhunter2.app.clearTables
import com.jobhunter2.app.json
import com.jobhunter2.app.outbox.Outbox
import com.jobhunter2.app.outbox.Outgoing
import com.jobhunter2.app.repository
import com.jobhunter2.app.viewModelTest
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Spec 005, FR-7 and FR-17. */
class SignInViewModelTest {
    private val signIn = SignInIntent.SignIn(ContextWrapper(null))
    private val google = FakeGoogleAccounts(GoogleAnswer.Closed)
    private val outgoing = FakeOutgoingDao()
    private val saved = FakeApplicationDao()

    @Test
    fun `ac11 the button works after every failure`() =
        test(FakeSessionStore(null)) { viewModel ->
            viewModel.onIntent(signIn)
            assertEquals(SignInState(), viewModel.state.value)
            google.answer = GoogleAnswer.NoAccount
            viewModel.onIntent(signIn)
            assertEquals(SignInState(failure = SignInFailure.NO_GOOGLE_ACCOUNT), viewModel.state.value)
            google.answer = GoogleAnswer.Token("token")
            viewModel.onIntent(signIn)
            assertEquals(
                SignInAnswer.Entered(needsCriteria = false),
                viewModel.state.value.entered,
            )
        }

    @Test
    fun `a second tap does not open a second window`() =
        test(FakeSessionStore(null)) { viewModel ->
            gate = CompletableDeferred()
            repeat(2) { viewModel.onIntent(signIn) }
            assertTrue(viewModel.state.value.isBusy)
            gate.complete(Unit)
            assertEquals(1, google.nonces.size)
        }

    @Test
    fun `ac20 another person can refuse and then agree`() =
        test(FakeSessionStore(null, owner = "somebody else")) { viewModel ->
            google.answer = GoogleAnswer.Token("token")
            outgoing.insert(Outgoing("k", "text", 0))
            repeat(2) {
                viewModel.onIntent(signIn)
                assertEquals(SignInState(unsent = Unsent(vacancies = 1, changes = 0)), viewModel.state.value)
                if (it == 0) viewModel.onIntent(SignInIntent.Refuse)
            }
            viewModel.onIntent(SignInIntent.Enter)
            assertEquals(
                SignInAnswer.Entered(needsCriteria = false),
                viewModel.state.value.entered,
            )
            assertEquals(emptyList(), outgoing.rows.value)
        }

    private var gate = CompletableDeferred(Unit)

    private fun test(sessions: FakeSessionStore, body: suspend (SignInViewModel) -> Unit) =
        viewModelTest { dispatcher ->
            val server =
                FakeServer(dispatcher) {
                    gate.await()
                    when (it.url.encodedPath) {
                        "/sign-in/nonce" -> json("""{"nonce":"n"}""")
                        "/sign-in" -> json("""{"session":"s","account_id":"a"}""")
                        "/profile" -> json(PROFILE)
                        else -> respond("", HttpStatusCode.NoContent)
                    }
                }
            val applications = repository(server, dispatcher, saved, sessions)
            val scope = appScope(dispatcher)
            val outbox = Outbox(outgoing, server.api(sessions), applications, scope, { true }, schedule = {})
            val clear = suspend { clearTables(outgoing, saved) }
            body(
                SignInViewModel(Account(sessions, server.api(sessions), google, outbox, applications, scope, clear) {}),
            )
        }
}

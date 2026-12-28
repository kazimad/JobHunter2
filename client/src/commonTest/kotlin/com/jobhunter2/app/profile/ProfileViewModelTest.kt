package com.jobhunter2.app.profile

import com.jobhunter2.app.ACCOUNT
import com.jobhunter2.app.CRITERIA
import com.jobhunter2.app.FakeApplicationDao
import com.jobhunter2.app.FakeGoogleAccounts
import com.jobhunter2.app.FakeOutgoingDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.FakeSessionStore
import com.jobhunter2.app.PROFILE
import com.jobhunter2.app.SESSION
import com.jobhunter2.app.account.Account
import com.jobhunter2.app.account.Unsent
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.appScope
import com.jobhunter2.app.clearTables
import com.jobhunter2.app.json
import com.jobhunter2.app.outbox.Outbox
import com.jobhunter2.app.outbox.Outgoing
import com.jobhunter2.app.profile.ProfileState.Deletion
import com.jobhunter2.app.profile.ProfileState.Saved
import com.jobhunter2.app.repository
import com.jobhunter2.app.viewModelTest
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Spec 004, AC-38, AC-43 and FR-23, and the sign-out of spec 005. */
class ProfileViewModelTest {
    private val outgoing = FakeOutgoingDao()
    private val saved = FakeApplicationDao()
    private val vacancies = MutableStateFlow(0)
    private var answers = 0
    private var deletion: suspend () -> ApiFailure? = { error("Nobody asked to delete") }

    @Test
    fun `shows what the server has every time it opens`() =
        test { server, viewModel ->
            server.answer = { json("""{"code":"not_found"}""", HttpStatusCode.NotFound) }
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(ProfileState(true, Saved(null, hasCv = false)), viewModel.state.value)

            server.answer = { json(PROFILE.dropLast(1) + ""","cv":"Android developer"}""") }
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(ProfileState(true, Saved(CRITERIA, hasCv = true)), viewModel.state.value)

            // What the server said before is still true without a network.
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(ProfileState(true, Saved(CRITERIA, hasCv = true)), viewModel.state.value)
        }

    @Test
    fun `without an answer it says so`() =
        test { server, viewModel ->
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(null to ApiFailure.ServerSilent, viewModel.state.value.let { it.saved to it.failure })
        }

    @Test
    fun `without a session there is no error`() {
        val sessions = FakeSessionStore(null)
        test(sessions) { _, viewModel ->
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(ProfileState(isSignedIn = false), viewModel.state.value)
            sessions.save(SESSION, ACCOUNT)
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(ProfileState(true, Saved(CRITERIA, hasCv = false)), viewModel.state.value)
        }
    }

    @Test
    fun `ac43 nothing is deleted without an answer`() =
        test { _, viewModel ->
            vacancies.value = 21
            viewModel.onIntent(ProfileIntent.DeleteEverything)
            assertNull(viewModel.state.value.deletion)
            viewModel.onIntent(ProfileIntent.AskToDelete)
            assertEquals(21 to Deletion.Asking(), viewModel.state.value.let { it.vacancies to it.deletion })
            viewModel.onIntent(ProfileIntent.KeepEverything)
            assertNull(viewModel.state.value.deletion)
            assertEquals(0, answers)
        }

    @Test
    fun `ac27 a failure stays in the question and the next try works`() {
        val sessions = FakeSessionStore()
        test(sessions) { _, viewModel ->
            viewModel.onIntent(ProfileIntent.Shown)
            viewModel.onIntent(ProfileIntent.AskToDelete)
            deletion = { ApiFailure.ServerSilent }
            viewModel.onIntent(ProfileIntent.DeleteEverything)
            assertEquals(Deletion.Asking(ApiFailure.ServerSilent), viewModel.state.value.deletion)
            assertNotNull(viewModel.state.value.saved)

            val gate = CompletableDeferred<Unit>()
            deletion = {
                gate.await()
                sessions.clear()
                null
            }
            viewModel.onIntent(ProfileIntent.DeleteEverything)
            // The second tap and "Back" come too late.
            viewModel.onIntent(ProfileIntent.DeleteEverything)
            viewModel.onIntent(ProfileIntent.KeepEverything)
            assertEquals(Deletion.Running to 2, viewModel.state.value.deletion to answers)
            gate.complete(Unit)
            assertEquals(ProfileState(isSignedIn = false, deletion = Deletion.Done), viewModel.state.value)

            sessions.save(SESSION, ACCOUNT)
            assertNull(viewModel.state.value.deletion)
        }
    }

    @Test
    fun `an old answer does not come back after the deletion`() =
        test { server, viewModel ->
            val gate = CompletableDeferred<Unit>()
            server.answer = {
                gate.await()
                json(PROFILE)
            }
            viewModel.onIntent(ProfileIntent.Shown)
            viewModel.onIntent(ProfileIntent.AskToDelete)
            deletion = { null }
            viewModel.onIntent(ProfileIntent.DeleteEverything)
            gate.complete(Unit)
            assertNull(viewModel.state.value.saved)
        }

    /** The other person came through another window, and there is no network to ask about them. */
    @Test
    fun `spec 005 ac20 nothing of the old person stays without a network`() {
        val sessions = FakeSessionStore()
        test(sessions) { server, viewModel ->
            viewModel.onIntent(ProfileIntent.Shown)
            assertNotNull(viewModel.state.value.saved)
            server.answer = { throw IOException("no network") }
            sessions.save("another session", "another")
            assertEquals(null to ApiFailure.ServerSilent, viewModel.state.value.let { it.saved to it.failure })
        }
    }

    @Test
    fun `spec 005 ac17 a sign-out waits for a yes when something is not sent`() {
        val sessions = FakeSessionStore()
        test(sessions) { _, viewModel ->
            repeat(2) { outgoing.insert(Outgoing("k$it", "text", 0)) }
            viewModel.onIntent(ProfileIntent.SignOut)
            assertEquals(Unsent(vacancies = 2, changes = 0), viewModel.state.value.unsent)
            viewModel.onIntent(ProfileIntent.KeepUnsent)
            assertEquals(ProfileState(isSignedIn = true), viewModel.state.value)
            assertEquals(SESSION to 2, sessions.session.value to outgoing.rows.value.size)

            viewModel.onIntent(ProfileIntent.SignOut)
            viewModel.onIntent(ProfileIntent.LoseUnsent)
            assertEquals(ProfileState(isSignedIn = false, isSignedOut = true), viewModel.state.value)
            assertEquals(null to 0, sessions.session.value to outgoing.rows.value.size)
        }
    }

    @Test
    fun `spec 005 ac16 a sign-out asks nothing when everything is sent`() =
        test { _, viewModel ->
            viewModel.onIntent(ProfileIntent.Shown)
            viewModel.onIntent(ProfileIntent.SignOut)
            assertEquals(ProfileState(isSignedIn = false, isSignedOut = true), viewModel.state.value)
        }

    private fun test(
        sessions: FakeSessionStore = FakeSessionStore(),
        body: suspend (FakeServer, ProfileViewModel) -> Unit,
    ) = viewModelTest { dispatcher ->
        val server = FakeServer(dispatcher) { json(PROFILE) }
        val api = server.api(sessions)
        val applications = repository(server, dispatcher, saved, sessions)
        val scope = appScope(dispatcher)
        val outbox = Outbox(outgoing, api, applications, scope, { true }, schedule = {})
        val account =
            Account(
                sessions,
                api,
                FakeGoogleAccounts(),
                outbox,
                applications,
                scope,
                { clearTables(outgoing, saved) },
            ) {}
        val viewModel =
            ProfileViewModel(api, account, vacancies) {
                answers++
                deletion()
            }
        body(server, viewModel)
    }
}

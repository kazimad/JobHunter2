package com.jobhunter2.app.account

import android.content.ContextWrapper
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.Change
import com.jobhunter2.api.SignedIn
import com.jobhunter2.app.ACCOUNT
import com.jobhunter2.app.FakeApplicationDao
import com.jobhunter2.app.FakeGoogleAccounts
import com.jobhunter2.app.FakeOutgoingDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.FakeSessionStore
import com.jobhunter2.app.PROFILE
import com.jobhunter2.app.SESSION
import com.jobhunter2.app.appScope
import com.jobhunter2.app.clearTables
import com.jobhunter2.app.json
import com.jobhunter2.app.list
import com.jobhunter2.app.outbox.Outbox
import com.jobhunter2.app.outbox.OutgoingStatus
import com.jobhunter2.app.repository
import com.jobhunter2.app.row
import com.jobhunter2.app.storage.ApplicationRepository
import com.jobhunter2.app.viewModelTest
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Test names start with the acceptance criterion from `docs/specs/005-sign-in-and-limits.md`. */
class AccountTest {
    private val outgoing = FakeOutgoingDao()
    private val saved = FakeApplicationDao()
    private val google = FakeGoogleAccounts()
    private val activity = ContextWrapper(null)

    /** What the server has: sessions with the lists of their people. The person of [SESSION] is [ACCOUNT]. */
    private val lists = mutableMapOf(SESSION to list(row("mine")))
    private var profile = PROFILE

    /** The session and the account that the next sign-in gets. */
    private var next = NEW to ACCOUNT
    private var isOnline = true

    /** Null means a usual answer. */
    private var special: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData? = { null }

    @Test
    fun `ac1 the first sign-in opens the criteria`() =
        test(FakeSessionStore(null)) {
            profile = ""
            enter(needsCriteria = true)
            assertEquals(listOf("nonce-of-server"), google.nonces)
            assertEquals(NEW to ACCOUNT, sessions.session.value to sessions.owner.value)
            assertNull(server.requests.first().headers[HttpHeaders.Authorization])
        }

    /** Nobody knows if there are criteria, and a form over them would be wrong. */
    @Test
    fun `ac1 a silent server does not open the criteria`() =
        test(FakeSessionStore(null)) {
            special = { if (it.path == "/profile") throw IOException("no network") else null }
            enter()
            profile = """{"criteria":{"work_modes":["on_the_moon"]},"updated_at":"2026-12-25T10:00:00Z"}"""
            special = { null }
            enter()
        }

    @Test
    fun `ac11 every reason has its own answer`() =
        test(FakeSessionStore(null)) {
            fun code(code: String, status: HttpStatusCode, path: String = "/sign-in"): suspend () -> Unit =
                { special = { if (it.path == path) json("""{"code":"$code"}""", status) else null } }

            fun google(answer: GoogleAnswer): suspend () -> Unit = { google.answer = answer }
            val cases =
                listOf(
                    google(GoogleAnswer.Closed) to null,
                    google(GoogleAnswer.NoAccount) to SignInFailure.NO_GOOGLE_ACCOUNT,
                    google(GoogleAnswer.NoAnswer) to SignInFailure.NO_ANSWER,
                    code("not_invited", HttpStatusCode.Forbidden) to SignInFailure.NOT_INVITED,
                    code("unauthorized", HttpStatusCode.Unauthorized) to SignInFailure.REJECTED,
                    code("bad_request", HttpStatusCode.BadRequest) to SignInFailure.REJECTED,
                    code("unavailable", HttpStatusCode.ServiceUnavailable) to SignInFailure.NO_ANSWER,
                    code("too_many_requests", HttpStatusCode.TooManyRequests) to SignInFailure.TOO_MANY_ATTEMPTS,
                    code("too_many_requests", HttpStatusCode.TooManyRequests, "/sign-in/nonce") to
                        SignInFailure.TOO_MANY_ATTEMPTS,
                    suspend { isOnline = false } to SignInFailure.NO_ANSWER,
                )
            for ((prepare, reason) in cases) {
                google.answer = GoogleAnswer.Token("token-of-google")
                special = { null }
                prepare()
                val expected = reason?.let { SignInAnswer.Failed(it) } ?: SignInAnswer.Closed
                assertEquals(expected, account.signIn(activity))
                assertNull(sessions.session.value)
            }
            // The window must offer the other accounts too.
            assertEquals(1, google.forgotten)
        }

    @Test
    fun `ac16 after a sign-out there is nothing on the phone and no session on the server`() =
        test {
            outbox.add("text")
            applications.refresh()
            special = { if (it.path.startsWith("/applications")) throw IOException("no network") else null }
            applications.change("mine", ApplicationPatch(status = ApplicationStatus.APPLIED))
            assertEquals(Unsent(vacancies = 0, changes = 1), account.unsent())
            account.signOut()
            assertNothingLeft()
            assertNull(sessions.owner.value)
            val last = server.requests.last()
            assertEquals("/sign-out" to "Bearer $SESSION", last.path to last.headers[HttpHeaders.Authorization])
            assertEquals(1, google.forgotten)
        }

    @Test
    fun `ac17 the app knows what is not sent`() =
        test {
            applications.refresh()
            isOnline = false
            repeat(2) { outbox.add("text $it") }
            applications.change("mine", ApplicationPatch(note = Change.To("call them")))
            assertEquals(Unsent(vacancies = 2, changes = 1), account.unsent())
        }

    @Test
    fun `ac18 a sign-out works without a network`() =
        test {
            applications.refresh()
            isOnline = false
            outbox.add("text")
            account.signOut()
            assertNothingLeft()
            assertFalse(account.isSignedIn.first())
        }

    @Test
    fun `ac19 the same person goes on after the end of the session`() =
        test {
            applications.refresh()
            lists.clear()
            val key = outbox.add("text")
            assertEquals(OutgoingStatus.WRONG_TOKEN, outgoing.find(key)?.status)
            assertEquals(ACCOUNT, sessions.owner.value)
            lists[NEW] = list(row("mine"))
            enter()
            assertEquals(OutgoingStatus.SENT, outgoing.find(key)?.status)
            assertTrue("mine" in saved.rows.value)
        }

    @Test
    fun `ac20 another person has to decide about what is not sent`() =
        test {
            applications.refresh()
            lists.clear()
            next = NEW to "another"
            lists[NEW] = list(row("theirs"))
            val key = outbox.add("a text of the first person")
            val doubt = account.signIn(activity) as SignInAnswer.Doubt
            assertEquals(Unsent(vacancies = 1, changes = 0), doubt.unsent)

            account.refuse(doubt.signedIn)
            assertEquals(SESSION to ACCOUNT, sessions.session.value to sessions.owner.value)
            assertEquals(OutgoingStatus.WRONG_TOKEN, outgoing.find(key)?.status)
            assertTrue("mine" in saved.rows.value)
            assertEquals("Bearer $NEW", server.requests.last { it.path == "/sign-out" }.headers["Authorization"])

            assertEquals(
                SignInAnswer.Entered(needsCriteria = false),
                account.enter(doubt.signedIn),
            )
            assertNothingLeft()
            assertEquals("another", sessions.owner.value)
            applications.refresh()
            assertEquals(setOf("theirs"), saved.rows.value.keys)
            assertEquals(emptyList(), server.sentAs(NEW))
        }

    @Test
    fun `ac20 there is no question when everything is sent`() =
        test {
            applications.refresh()
            next = NEW to "another"
            assertEquals(SignInAnswer.Entered(needsCriteria = false), account.signIn(activity))
            assertNothingLeft()
        }

    /** The sender already has the text and waits for the server, and then the session is of another person. */
    @Test
    fun `ac20 a vacancy on its way does not go to the account of another person`() =
        test {
            val gate = CompletableDeferred<Unit>()
            special = {
                if (it.method == HttpMethod.Delete) gate.await()
                null
            }
            applications.delete("mine")
            outbox.add("a text of the first person")
            next = NEW to "another"
            lists[NEW] = list()
            account.enter((account.signIn(activity) as SignInAnswer.Doubt).signedIn)
            gate.complete(Unit)
            outbox.sendAll()
            assertEquals(emptyList(), server.sentAs(NEW))
        }

    /** The server has done it, but its answer is late. */
    @Test
    fun `ac16 an answer after the sign-out leaves nothing on the phone`() =
        test {
            val gate = CompletableDeferred<Unit>()
            special = {
                if (it.path == "/vacancies" || it.path == "/applications") gate.await()
                null
            }
            val list = async { applications.refresh() }
            outbox.add("text")
            account.signOut()
            gate.complete(Unit)
            list.await()
            assertNothingLeft()
        }

    @Test
    fun `ac21 and ac32 what was here before the first sign-in goes to the first person`() =
        test(FakeSessionStore(null)) {
            val key = outbox.add("text")
            assertEquals(OutgoingStatus.NOT_CONNECTED, outgoing.find(key)?.status)
            enter()
            assertEquals(OutgoingStatus.SENT, outgoing.find(key)?.status)
            assertEquals(1, server.sentAs(NEW).size)
        }

    @Test
    fun `nfr2 an answer does not show the secrets`() {
        assertFalse("secret" in GoogleAnswer.Token("secret").toString())
        assertFalse("secret" in SignInAnswer.Doubt(SignedIn("secret", ACCOUNT), Unsent(1, 1)).toString())
    }

    private class Phone(
        scope: TestScope,
        val sessions: FakeSessionStore,
        val server: FakeServer,
        val applications: ApplicationRepository,
        val outbox: Outbox,
        val account: Account,
    ) : CoroutineScope by scope

    private suspend fun Phone.enter(needsCriteria: Boolean = false) =
        assertEquals(SignInAnswer.Entered(needsCriteria), account.signIn(activity))

    private suspend fun assertNothingLeft() {
        assertEquals(
            listOf(0, 0, 0, 0),
            listOf(outgoing.rows, saved.changes).map { it.value.size } + saved.rows.value.size +
                saved.analyses.value.size,
        )
        assertNull(saved.refresh.value)
    }

    private val HttpRequestData.path get() = url.encodedPath

    private fun FakeServer.sentAs(session: String) =
        requests.filter { it.path == "/vacancies" && it.headers[HttpHeaders.Authorization] == "Bearer $session" }

    private fun test(sessions: FakeSessionStore = FakeSessionStore(), body: suspend Phone.() -> Unit) =
        viewModelTest { dispatcher ->
            val server =
                FakeServer(dispatcher) { request ->
                    if (!isOnline) throw IOException("no network")
                    special(request) ?: answer(request)
                }
            val applications = repository(server, dispatcher, saved, sessions)
            val scope = appScope(dispatcher)
            val outbox = Outbox(outgoing, server.api(sessions), applications, scope, { isOnline }, schedule = {})
            val account =
                Account(
                    sessions,
                    server.api(sessions),
                    google,
                    outbox,
                    applications,
                    scope,
                    { clearTables(outgoing, saved) },
                ) {
                    applications.resume()
                    outbox.resume()
                }
            Phone(this, sessions, server, applications, outbox, account).body()
        }

    private fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
        val list = lists[request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")]
        return when {
            request.path == "/sign-in/nonce" -> json("""{"nonce":"nonce-of-server"}""")
            request.path == "/sign-in" -> {
                lists.getOrPut(next.first) { list() }
                json("""{"session":"${next.first}","account_id":"${next.second}"}""")
            }
            list == null -> json("""{"code":"unauthorized"}""", HttpStatusCode.Unauthorized)
            request.path == "/applications" -> json(list)
            request.path == "/vacancies" -> json("""{"id":"v1"}""", HttpStatusCode.Accepted)
            request.path == "/profile" && profile.isEmpty() ->
                json("""{"code":"not_found"}""", HttpStatusCode.NotFound)
            request.path == "/profile" -> json(profile)
            else -> respond("", HttpStatusCode.NoContent)
        }
    }

    private companion object {
        const val NEW = "a-new-session"
    }
}

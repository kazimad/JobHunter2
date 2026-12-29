package com.jobhunter2.app.storage

import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.app.FakeApplicationDao
import com.jobhunter2.app.FakeGoogleAccounts
import com.jobhunter2.app.FakeOutgoingDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.FakeSessionStore
import com.jobhunter2.app.account.Account
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.appScope
import com.jobhunter2.app.clearTables
import com.jobhunter2.app.json
import com.jobhunter2.app.list
import com.jobhunter2.app.outbox.Outbox
import com.jobhunter2.app.repository
import com.jobhunter2.app.row
import com.jobhunter2.app.time
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodedPath
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Spec 004, FR-22, FR-23 and FR-25. */
@OptIn(ExperimentalCoroutinesApi::class)
class DataDeletionTest {
    private val outgoing = FakeOutgoingDao()
    private val saved = FakeApplicationDao()
    private val sessions = FakeSessionStore()
    private val google = FakeGoogleAccounts()
    private val deleted = CompletableDeferred<Unit>()

    /** What the server is asked, without the reading. */
    private val changes = mutableListOf<String>()
    private var isOnline = true

    /** Starts at once and does not wait for its turn. */
    private lateinit var eager: CoroutineDispatcher

    @Test
    fun `ac26 ac41 nothing is left and nothing is sent any more`() =
        test { phone ->
            isOnline = false
            phone.outbox.add("text")
            phone.applications.change("v1", applied)
            isOnline = true
            changes.clear()

            val deletion = async(eager) { phone.deletion.deleteEverything() }
            // The network is back in the middle of the deletion, and the user shares one more vacancy.
            val sending = listOf(launch(eager) { phone.outbox.sendAll() }, launch(eager) { phone.applications.push() })
            phone.outbox.add("another text")
            deleted.complete(Unit)
            assertNull(deletion.await())
            sending.forEach { it.join() }

            assertEquals(listOf("DELETE /profile"), changes)
            assertEmpty()
        }

    @Test
    fun `what is on its way comes to the server before the deletion`() =
        test { phone ->
            val gate = CompletableDeferred<Unit>()
            beforeAnswer = { if (it.method == HttpMethod.Post) gate.await() }
            deleted.complete(Unit)
            phone.outbox.add("text")
            val deletion = async(eager) { phone.deletion.deleteEverything() }
            assertEquals(listOf("POST /vacancies"), changes)
            gate.complete(Unit)
            assertNull(deletion.await())
            assertEquals(listOf("POST /vacancies", "DELETE /profile"), changes)
            assertEmpty()
        }

    @Test
    fun `ac27 the server is silent and the phone keeps everything`() =
        test { phone ->
            isOnline = false
            phone.outbox.add("text")
            phone.applications.change("v1", applied)
            assertEquals(ApiFailure.ServerSilent, phone.deletion.deleteEverything())
            assertNotNull(sessions.session.value)
            assertEquals(listOf(1, 1, 1), listOf(outgoing.unsent().size, saved.all().size, saved.changes().size))

            // It waits only for the deletion, so now everything goes.
            isOnline = true
            changes.clear()
            phone.outbox.sendAll()
            phone.applications.push()
            assertEquals(listOf("POST /vacancies", "PATCH /applications/v1"), changes)
        }

    @Test
    fun `ac42 the deletion goes on without the screen`() =
        test { phone ->
            val screen = launch(eager) { phone.deletion.deleteEverything() }
            screen.cancel()
            deleted.complete(Unit)
            assertEmpty()
        }

    @Test
    fun `a second deletion waits for the first one`() =
        test { phone ->
            val both = List(2) { async(eager) { phone.deletion.deleteEverything() } }
            deleted.complete(Unit)
            assertEquals(listOf(null, ApiFailure.SignedOut), both.awaitAll())
            assertEmpty()
        }

    @Test
    fun `an old answer does not bring the list back`() =
        test { phone ->
            val gate = CompletableDeferred<Unit>()
            beforeAnswer = { if (it.method == HttpMethod.Get) gate.await() }
            val refresh = async(eager) { phone.applications.refresh() }
            deleted.complete(Unit)
            assertNull(phone.deletion.deleteEverything())
            gate.complete(Unit)
            assertEquals(ApiFailure.SignedOut, refresh.await())
            assertEmpty()
        }

    private suspend fun assertEmpty() {
        assertEquals(emptyList(), outgoing.rows.value)
        assertEquals(emptyMap(), saved.rows.value)
        assertEquals(emptyList(), saved.changes.value)
        assertNull(saved.refresh.value)
        assertNull(sessions.session.value)
        assertNull(sessions.owner.value)
        assertEquals(1, google.forgotten)
    }

    private class Phone(
        val outbox: Outbox,
        val applications: ApplicationRepository,
        val deletion: DataDeletion,
    )

    private var beforeAnswer: suspend (HttpRequestData) -> Unit = {}

    /** The list has the application `v1`. */
    private fun test(test: suspend TestScope.(Phone) -> Unit) =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler).also { eager = it }
            val server = FakeServer(dispatcher) { answer(it) }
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
                ) {}
            val deletion =
                DataDeletion(server.api(sessions), applications, outbox, scope, sessions, account::clearPhone)
            applications.refresh()
            test(Phone(outbox, applications, deletion))
        }

    private suspend fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
        if (!isOnline) throw IOException("no network")
        if (request.method != HttpMethod.Get) changes += "${request.method.value} ${request.url.encodedPath}"
        beforeAnswer(request)
        return when (request.method) {
            HttpMethod.Get -> json(list(row("v1")))
            HttpMethod.Post -> json("""{"id":"v2"}""", HttpStatusCode.Accepted)
            HttpMethod.Patch -> json("""{"status":"applied","status_changed_at":"2026-12-25T10:00:00Z"}""")
            else -> {
                deleted.await()
                respond("", HttpStatusCode.NoContent)
            }
        }
    }

    private companion object {
        val applied = ApplicationPatch(ApplicationStatus.APPLIED, changedAt = time("2026-12-25T10:00:00Z"))
    }
}

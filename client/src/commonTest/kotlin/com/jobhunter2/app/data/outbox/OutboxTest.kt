package com.jobhunter2.app.data.outbox

import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancyText
import com.jobhunter2.app.ACCOUNT
import com.jobhunter2.app.FakeApplicationDao
import com.jobhunter2.app.FakeOutgoingDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.FakeSessionStore
import com.jobhunter2.app.SESSION
import com.jobhunter2.app.appScope
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.json
import com.jobhunter2.app.repository
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** Spec 002, FR-3. */
@OptIn(ExperimentalCoroutinesApi::class)
class OutboxTest {
    private val dao = FakeOutgoingDao()
    private val saved = FakeApplicationDao()
    private val sessions = FakeSessionStore()
    private var now = Instant.parse("2026-12-25T09:00:00Z")
    private var isOnline = true
    private val scheduled = mutableListOf<Int>()
    private val offline: Answer = { throw IOException("no network") }
    private val accepted: Answer = { json("""{"id":"v1"}""", HttpStatusCode.Accepted) }

    @Test
    fun `ac20 a vacancy waits for the network and goes without the user`() =
        test(offline) { server, outbox ->
            isOnline = false
            val key = outbox.add("text")
            assertEquals(OutgoingStatus.NO_NETWORK, dao.find(key)?.status)
            assertFalse(outbox.sendAll(), "The system must call again")

            server.answer = accepted
            assertTrue(outbox.sendAll())
            val sent = dao.find(key)!!
            assertEquals(listOf(OutgoingStatus.SENT, "v1", ""), listOf(sent.status, sent.vacancyId, sent.text))
            assertEquals(setOf<String?>(key), server.sent.map { it.headers["Idempotency-Key"] }.toSet())

            assertTrue(outbox.sendAll())
            assertEquals(3, server.sent.size)
        }

    @Test
    fun `ac21 the server gets the same text`() =
        test(accepted) { server, outbox ->
            val text = "Android Developer | Żółw \uD83D\uDEB2\r\nhttps://jobs.example.com/offer/42?utm_source=x \n"
            outbox.add(text)
            assertEquals(text, server.sent.single().text)
        }

    @Test
    fun `the vacancy is saved and scheduled before the first request`() =
        test({ error("not used") }) { server, outbox ->
            server.answer = {
                assertEquals(1, dao.rows.value.size)
                assertEquals(listOf(1), scheduled)
                accepted(it)
            }
            outbox.add("text")
            assertEquals(1, server.sent.size)
        }

    @Test
    fun `every failure is shown and only some are repeated`() =
        test(offline) { server, outbox ->
            val cases =
                listOf(
                    Triple(HttpStatusCode.Unauthorized, "unauthorized", OutgoingStatus.WRONG_TOKEN) to true,
                    Triple(HttpStatusCode.InternalServerError, "internal_error", OutgoingStatus.SERVER_SILENT) to true,
                    Triple(HttpStatusCode.TooManyRequests, "limit_reached", OutgoingStatus.LIMIT_REACHED) to false,
                    Triple(HttpStatusCode.BadRequest, "text_too_short", OutgoingStatus.TEXT_TOO_SHORT) to false,
                    Triple(HttpStatusCode.BadRequest, "text_too_long", OutgoingStatus.TEXT_TOO_LONG) to false,
                    Triple(HttpStatusCode.BadRequest, "of_tomorrow", OutgoingStatus.UNKNOWN) to false,
                )
            for ((case, isRepeated) in cases) {
                val (code, error, status) = case
                server.answer = { json("""{"code":"$error","request_id":"r1"}""", code) }
                val key = outbox.add("text")
                assertEquals(status, dao.find(key)?.status, error)
                assertEquals("r1".takeIf { status == OutgoingStatus.UNKNOWN }, dao.find(key)?.requestId)
                val before = server.sent.size
                outbox.resume()
                assertEquals(before + if (isRepeated) 1 else 0, server.sent.size, error)
                outbox.delete(key)
            }
        }

    @Test
    fun `spec 004 ac23 and ac24 a new session sends what waits`() =
        test(accepted, FakeSessionStore(null)) { server, outbox, sessions ->
            val key = outbox.add("text")
            assertEquals(OutgoingStatus.NOT_CONNECTED, dao.find(key)?.status)
            // Without a session another try is useless, so the system must not wake the phone for it.
            assertTrue(outbox.sendAll())
            assertEquals(0, server.sent.size)

            sessions.save(SESSION, ACCOUNT)
            outbox.resume()
            assertEquals(OutgoingStatus.SENT, dao.find(key)?.status)
            assertEquals("Bearer $SESSION", server.sent.single().headers[HttpHeaders.Authorization])
        }

    @Test
    fun `after the limit the user sends the same vacancy again`() =
        test({
            json("""{"code":"limit_reached","opens_at":"1970-01-02T00:00:00Z"}""", HttpStatusCode.TooManyRequests)
        }) { server, outbox ->
            val key = outbox.add("text")
            assertEquals(86_400_000, dao.find(key)?.opensAt)
            server.answer = accepted
            assertTrue(outbox.sendAll())
            assertEquals(1, server.sent.size)
            outbox.again(key)
            assertEquals(OutgoingStatus.SENT to null, dao.find(key)?.let { it.status to it.opensAt })
            assertEquals(
                1,
                server.sent
                    .map { it.headers["Idempotency-Key"] }
                    .distinct()
                    .size,
            )
            // A late tap does not send an accepted vacancy.
            outbox.again(key)
            assertEquals(2, server.sent.size)
        }

    @Test
    fun `the oldest vacancy goes first`() =
        test(offline) { server, outbox ->
            val texts = listOf("first", "second", "third")
            texts.forEach { outbox.add(it) }
            server.requests.clear()
            server.answer = accepted
            outbox.sendAll()
            assertEquals(texts, server.sent.map { it.text })
        }

    @Test
    fun `one bad vacancy does not stop the others`() =
        test(offline) { server, outbox ->
            val keys = listOf("bad", "good").map { outbox.add(it) }
            server.answer = { if (it.text == "bad") offline(it) else accepted(it) }
            assertFalse(outbox.sendAll())
            assertEquals(listOf(OutgoingStatus.SERVER_SILENT, OutgoingStatus.SENT), keys.map { dao.find(it)?.status })
        }

    @Test
    fun `two senders make one request`() =
        test(accepted) { server, outbox ->
            val gate = CompletableDeferred<Unit>()
            server.answer = {
                gate.await()
                accepted(it)
            }
            outbox.add("text")
            val worker = launch { outbox.sendAll() }
            outbox.resume()
            gate.complete(Unit)
            worker.join()
            assertEquals(1, server.sent.size)
        }

    @Test
    fun `ac41 a deleted vacancy is not sent and does not come back`() =
        test(offline) { server, outbox ->
            outbox.delete(outbox.add("text"))
            server.requests.clear()
            server.answer = accepted
            outbox.sendAll()
            assertEquals(0, server.sent.size)

            val gate = CompletableDeferred<Unit>()
            server.answer = {
                gate.await()
                accepted(it)
            }
            val key = outbox.add("text")
            outbox.delete(key)
            gate.complete(Unit)
            assertTrue(outbox.sendAll())
            assertEquals(emptyList(), dao.rows.value)
        }

    @Test
    fun `spec 003 ac52 an accepted vacancy is in the list without the list of the server`() =
        test(accepted) { server, outbox ->
            server.answer = { if (it.method == HttpMethod.Post) accepted(it) else offline(it) }
            outbox.add("text")
            val row =
                saved.rows.value
                    .getValue("v1")
                    .summary
            assertEquals(
                ApplicationStatus.DECIDING to VacancyStatus.PROCESSING,
                row.application.status to row.vacancy.status,
            )
        }

    /** The other order would find the old application by the link and delete it. */
    @Test
    fun `spec 003 ac53 a deletion goes before a new vacancy`() =
        test(offline) { server, outbox ->
            saved.deleteLater("v1")
            val key = outbox.add("https://jobs.example/1")
            assertEquals(listOf(HttpMethod.Delete), server.requests.map { it.method })
            assertEquals(OutgoingStatus.SERVER_SILENT, dao.find(key)?.status)
            server.requests.clear()
            server.answer = {
                if (it.method == HttpMethod.Delete) respond("", HttpStatusCode.NoContent) else accepted(it)
            }
            assertTrue(outbox.sendAll())
            assertEquals(listOf(HttpMethod.Delete, HttpMethod.Post), server.requests.take(2).map { it.method })
            assertEquals(OutgoingStatus.SENT, dao.find(key)?.status)
        }

    @Test
    fun `ac39 a corrected text is another vacancy`() =
        test({ json("""{"code":"text_too_short"}""", HttpStatusCode.BadRequest) }) { server, outbox ->
            val short = outbox.add("short")
            server.answer = accepted
            val key = outbox.add("not so short", replacedKey = short)
            assertNotEquals(short, key)
            assertEquals(listOf(key), dao.rows.value.map { it.key })
            assertEquals("not so short", server.sent.last().text)
        }

    @Test
    fun `an old sent vacancy leaves the phone and an unsent one stays`() =
        test(accepted) { server, outbox ->
            outbox.add("sent")
            server.answer = offline
            val waiting = outbox.add("waiting")
            now += 8.days
            val new = outbox.add("new")
            assertEquals(listOf(waiting, new), dao.rows.value.map { it.key })
        }

    @Test
    fun `a log cannot show the text`() =
        assertFalse(
            "secret" in OutgoingRow("k", "secret", 0).toString() + OutgoingRow("k", "secret", 0).toOutgoing(),
        )

    /** Without the requests for the list: the app asks for it after every accepted vacancy. */
    private val FakeServer.sent get() = requests.filter { it.method == HttpMethod.Post }

    private val HttpRequestData.text
        get() = (body as? TextContent)?.let { Json.decodeFromString<VacancyText>(it.text).text }

    private fun test(answer: Answer, body: suspend TestScope.(FakeServer, Outbox) -> Unit) =
        test(answer, sessions) { server, outbox, _ -> body(server, outbox) }

    private fun test(
        answer: Answer,
        sessions: FakeSessionStore,
        body: suspend TestScope.(FakeServer, Outbox, FakeSessionStore) -> Unit,
    ) = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val server = FakeServer(dispatcher, answer)
        val clock =
            object : Clock {
                override fun now() = now
            }
        val applications = repository(server, dispatcher, saved, sessions, clock)
        val schedule = { scheduled += dao.rows.value.size }
        val scope = appScope(dispatcher)
        body(
            server,
            RoomOutbox(dao, server.api(sessions), applications, scope, { isOnline }, schedule, clock),
            sessions,
        )
    }
}

private typealias Answer = suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData

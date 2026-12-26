package com.jobhunter2.server

import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.PageProblem
import com.jobhunter2.api.VacancyId
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.FactExtractor
import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.pages.LoadedPage
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Links in the API. Names of the tests are from spec 002. The loading itself is tested in `:pages`. */
class LinkApiTest : VacancyApiCase() {
    /** The database is common for all tests, and a known link is not loaded again. */
    private val link = "https://jobs.example.com/offer/${UUID.randomUUID()}?id=7"
    private val page = LoadedPage(VACANCY, null, "jobs.example.com", 50_000, 420)
    private val refusal = LoadedPage(null, PageProblem.BLOCKED, "jobs.example.com", 0, 80)

    @Test
    fun ac1_ac2_ac19_ac23_linkGetsAVerdict() {
        val logs =
            logsOf {
                server(FactExtractor(FakeLlm(ANSWER))::extract, { page }) {
                    val vacancy = result(send("Android Developer\n$link."))
                    assertEquals(VacancyStatus.DONE to Verdict.STOP, vacancy.status to vacancy.verdict)
                    assertEquals(VACANCY to link, vacancy.text to vacancy.sourceUrl)
                    assertContains(vacancy.text.orEmpty(), assertNotNull(vacancy.facts).workMode.quote)
                    assertEquals("jobs.example.com 50000 420 null", pageJournal(vacancy.id))
                    assertEquals(1, journalOf(vacancy.id))
                }
            }
        assertEquals(listOf(link), links.toList())
        assertEquals(listOf(VACANCY), texts.toList())
        assertContains(logs, "50000 bytes, 420 ms, read")
        for (secret in listOf("jobs.example.com", "offer", "id=7", "bike rental")) assertFalse(secret in logs, logs)
    }

    @Test
    fun textIsAbsentUntilThePageIsRead() {
        val gate = CompletableDeferred<Unit>()
        server({ fit }, { page.also { gate.await() } }) {
            val id = send(link)
            assertEquals(setOf("id", "status", "source_url", "application"), fieldsOf(id))
            gate.complete(Unit)
            assertEquals(Verdict.FIT, result(id).verdict)
        }
    }

    @Test
    fun ac3_longTextIsNotLoaded() =
        server({ fit }) {
            assertEquals(link, result(send("$VACANCY\n$link")).sourceUrl)
            assertEquals(0, links.size)
        }

    @Test
    fun ac5_ac6_textAfterARefusal() =
        server({ stop }, { refusal }) {
            val id = send(link)
            val refused = result(id)
            assertEquals(VacancyStatus.PAGE_UNAVAILABLE to PageProblem.BLOCKED, refused.status to refused.reason)
            assertEquals(setOf("id", "status", "reason", "source_url", "analyzed_at", "application"), fieldsOf(id))
            assertEquals("jobs.example.com 0 80 blocked", pageJournal(id))
            assertEquals(0, texts.size)

            assertEquals(HttpStatusCode.Accepted, put(id, VACANCY).status)
            val vacancy = result(id)
            assertEquals(Verdict.STOP, vacancy.verdict)
            assertEquals(link, vacancy.sourceUrl)
            assertNull(vacancy.reason)

            // The pasted text is the answer for this link now.
            assertReady(id, link)
            assertEquals(1, links.size)
        }

    @Test
    fun everyProblemHasItsReason() {
        for (problem in PageProblem.entries) {
            server({ fit }, { LoadedPage(null, problem, null, 0, 1) }) {
                assertEquals(problem, result(send("$link&problem=$problem")).reason)
            }
        }
        assertEquals(0, texts.size)
    }

    @Test
    fun ac24_ac25_textOfAWrongLengthIsNotAnalysed() {
        val pages =
            mapOf(
                "a".repeat(20_001) to PageProblem.TOO_LARGE,
                "a".repeat(100) to PageProblem.NO_TEXT,
                "" to PageProblem.NO_TEXT,
                "a".repeat(100) + " https://example.com/" + "a".repeat(200) to PageProblem.NO_TEXT,
            )
        for ((text, problem) in pages) {
            server({ fit }, { page.copy(text = text) }) {
                val vacancy = result(send("$link&length=${text.length}"))
                assertEquals(problem, vacancy.reason)
                assertNull(vacancy.text)
                assertEquals("jobs.example.com 50000 420 ${problem.name.lowercase()}", pageJournal(vacancy.id))
            }
        }
        assertEquals(0, texts.size)
    }

    @Test
    fun ac18_sameSendingTwiceIsOneLoading() {
        val gate = CompletableDeferred<Unit>()
        server({ fit }, { refusal.also { gate.await() } }) {
            val key = UUID.randomUUID().toString()
            val ids = coroutineScope { List(8) { async { send(link, key) } }.awaitAll() }
            gate.complete(Unit)
            val id = ids.distinct().single()
            result(id)
            // The answer got lost, and the app repeats the request after the refusal.
            assertEquals(id, send(link, key))
            delay(50.milliseconds)
            assertEquals(1, links.size)
        }
    }

    @Test
    fun sameLinkFromTwoSendingsIsOneLoading() {
        val gate = CompletableDeferred<Unit>()
        server({ fit }, { page.also { gate.await() } }) {
            val ids = coroutineScope { List(8) { async { send(link, UUID.randomUUID().toString()) } }.awaitAll() }
            gate.complete(Unit)
            result(ids.distinct().single())
            assertEquals(1, links.size)
            assertEquals(1, texts.size)
        }
    }

    @Test
    fun ac28_knownLinkIsReady() {
        val results = listOf(fit, stop, Extraction.NotAVacancy(record), Extraction.UnsupportedLanguage(record))
        for ((index, extraction) in results.withIndex()) {
            server({ extraction }, { page }) {
                val before = result(send("$link&n=$index"))
                assertReady(before.id, "Look: $link&utm_source=mail&n=$index&fbclid=1#apply")
                assertEquals(before, read(before.id))
                assertEquals(index + 1, links.size)
                assertEquals(index + 1, texts.size)
            }
        }
    }

    @Test
    fun ac29_refusedLinkIsLoadedAgain() {
        val pages = ArrayDeque(listOf(refusal, refusal, page))
        server({ fit }, { pages.removeFirst() }) {
            val first = UUID.randomUUID().toString()
            val second = UUID.randomUUID().toString()
            val id = send(link, first)
            result(id)
            assertEquals(id, send(link, second))
            assertEquals(PageProblem.BLOCKED, result(id).reason)
            // The app repeats the second sending: it is not a new action of the user.
            assertEquals(id, send(link, second))
            assertEquals(PageProblem.BLOCKED, result(id).reason)
            assertEquals(2, links.size)

            assertEquals(id, send(link))
            val vacancy = result(id)
            assertEquals(Verdict.FIT, vacancy.verdict)
            assertNull(vacancy.reason)
        }
    }

    @Test
    fun ac34_linkInsideATextIsNotKnown() =
        server({ fit }, { page }) {
            val withText = send("$VACANCY\n$link")
            result(withText)
            val withLink = send(link)
            assertNotEquals(withText, withLink)
            result(withLink)
            assertEquals(1, links.size)
        }

    @Test
    fun ac35_restartDoesNotLoadThePageAgain() {
        lateinit var id: String
        val running = CompletableDeferred<Unit>()
        server({
            running.complete(Unit)
            CompletableDeferred<Extraction>().await()
        }, { page }) {
            id = send(link)
            running.await()
        }
        server({ fit }, restart = true) { assertEquals(Verdict.FIT, result(id).verdict) }
        assertEquals(1, links.size)
    }

    @Test
    fun restartDuringTheLoadingBeginsItAgain() {
        lateinit var id: String
        val running = CompletableDeferred<Unit>()
        server({ fit }, {
            running.complete(Unit)
            CompletableDeferred<LoadedPage>().await()
        }) {
            id = send(link)
            running.await()
        }
        server({ fit }, { page }, restart = true) { assertEquals(Verdict.FIT, result(id).verdict) }
    }

    @Test
    fun ac36_failedAnalysisOfAPageIsRepeatedWithoutTheLoading() {
        val results = ArrayDeque(listOf(Extraction.Failed(FailureReason.UNAVAILABLE, record), fit))
        server({ results.removeFirst() }, { page }) {
            val id = send(link)
            assertEquals(VacancyStatus.FAILED, result(id).status)
            assertEquals(id, send(link))
            assertEquals(Verdict.FIT, result(id).verdict)
            assertEquals(1, links.size)
            assertEquals(2, texts.size)
        }
    }

    @Test
    fun crashOfTheLoaderIsAFailureWithoutTheLink() {
        val logs =
            logsOf {
                server({ fit }, { if (links.size == 1) throw IllegalStateException(it) else page }) {
                    val id = send(link)
                    assertEquals(VacancyStatus.FAILED, result(id).status)
                    // There is no text yet, so the page is loaded.
                    assertEquals(id, send(link))
                    assertEquals(Verdict.FIT, result(id).verdict)
                }
            }
        assertFalse("offer" in logs, logs)
    }

    /** The user did not wait for a slow site. */
    @Test
    fun textDuringTheLoadingWins() {
        val gate = CompletableDeferred<Unit>()
        val running = CompletableDeferred<Unit>()
        server({ if (it == VACANCY) stop else fit }, {
            running.complete(Unit)
            page.also { gate.await() }
        }) {
            val id = send(link)
            running.await()
            val pasted = VACANCY.replace("in the office 2 days a week", "online every day")
            put(id, pasted)
            assertEquals(Verdict.FIT, result(id).verdict)
            gate.complete(Unit)
            withTimeout(5.seconds) { while (pageJournal(id) == null) delay(10.milliseconds) }
            assertEquals(pasted, read(id).text)
            assertEquals(listOf(pasted), texts.toList())
        }
    }

    @Test
    fun strangeLinksDoNotBreakTheIntake() =
        server({ fit }, { LoadedPage(null, PageProblem.BAD_LINK, null, 0, 0) }) {
            for (strange in listOf(
                "https://[",
                "HTTP://EXAMPLE.COM:99999/",
                "https://example.com/" + "a".repeat(9_000),
            )) {
                assertEquals(PageProblem.BAD_LINK, result(send(strange)).reason, strange.take(50))
            }
            for (other in listOf("ftp://example.com/1", "www.example.com", "https://\u0000")) {
                post(other).assertError(HttpStatusCode.BadRequest, ErrorCode.TEXT_TOO_SHORT)
            }
        }

    private suspend fun ApplicationTestBuilder.assertReady(id: String, text: String) {
        val response = post(text)
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(id, Json.decodeFromString<VacancyId>(response.bodyAsText()).id)
    }

    /** Null while there are no rows. */
    private suspend fun pageJournal(id: String): String? =
        ask(
            "select string_agg(concat_ws(' ', site, size_bytes, duration_ms, coalesce(reason, 'null')), '; ') " +
                "from page_loads where vacancy_id = '$id'",
        )
}

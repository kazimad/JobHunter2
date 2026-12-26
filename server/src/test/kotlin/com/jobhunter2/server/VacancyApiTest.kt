package com.jobhunter2.server

import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.MinRate
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.RateAnswer
import com.jobhunter2.analysis.RateFact
import com.jobhunter2.analysis.StopFactor
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.FactExtractor
import com.jobhunter2.extraction.FailureReason
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** The whole way through the API on a real database. Only the LLM is not real. `s2` is spec 002, other names are from spec 001. */
class VacancyApiTest : VacancyApiCase() {
    @Test
    fun s2_ac3_textWithALinkGetsAVerdict() {
        val text = "$VACANCY\nApply: https://jobs.example.com/offer/42?mail=me."
        val logs =
            logsOf {
                server(FactExtractor(FakeLlm(ANSWER))::extract) {
                    val id = send(text)
                    val vacancy = result(id)
                    assertEquals(VacancyStatus.DONE, vacancy.status)
                    assertEquals(Verdict.STOP, vacancy.verdict)
                    assertEquals(listOf(StopFactor(Field.WORK_MODE, listOf("remote"))), vacancy.stopFactors)
                    assertEquals(
                        listOf(Field.REGION, Field.ENGLISH, Field.EXCLUSIVITY).toSet(),
                        vacancy.questions?.toSet(),
                    )
                    assertEquals(text, vacancy.text)
                    // The text names no company, so the one from the LLM is invented (spec 003, AC-1 and AC-2).
                    assertEquals("Senior Android Developer" to null, vacancy.title to vacancy.company)
                    assertEquals("https://jobs.example.com/offer/42?mail=me", vacancy.sourceUrl)
                    assertNotNull(vacancy.analyzedAt)

                    val facts = Json.parseToJsonElement(get(id).bodyAsText()).jsonObject["facts"]
                    assertEquals(
                        """{"value":"not_stated","quote":"","unverified":false}""",
                        facts?.jsonObject["exclusivity"].toString(),
                    )
                }
            }
        assertContains(logs, "DONE, 1 calls, \$0.003, ")
        for (secret in listOf("bike rental", "jobs.example.com", "mail=me")) assertFalse(secret in logs, logs)
    }

    @Test
    fun ac18_journalHasTheModelThePromptAndThePrice() =
        server(FactExtractor(FakeLlm(ANSWER))::extract) {
            val id = send(VACANCY)
            result(id)
            val columns = "concat_ws(' ', model, prompt_version, calls, input_tokens, output_tokens, cost_usd, error)"
            val row = ask("select $columns from llm_runs where vacancy_id = '$id'")!!
            assertTrue(Regex("fake-1 facts-[0-9a-f]{8} 1 1000 100 0\\.003000").matches(row), row)
        }

    @Test
    fun resultWithoutAVerdictHasOnlyTheStatus() {
        val results =
            mapOf(
                VacancyStatus.NOT_A_VACANCY to Extraction.NotAVacancy(record),
                VacancyStatus.UNSUPPORTED_LANGUAGE to Extraction.UnsupportedLanguage(record),
                VacancyStatus.FAILED to Extraction.Failed(FailureReason.TIMEOUT, record),
            )
        for ((status, extraction) in results) {
            server({ extraction }) {
                val id = send(VACANCY)
                assertEquals(status, result(id).status)
                assertEquals(setOf("id", "status", "text", "analyzed_at", "application"), fieldsOf(id))
            }
        }
    }

    @Test
    fun answerDoesNotWaitForTheAnalysis() {
        val gate = CompletableDeferred<Unit>()
        server({ fit.also { gate.await() } }) {
            val id = send(VACANCY)
            assertEquals(VacancyStatus.PROCESSING, read(id).status)
            assertEquals(setOf("id", "status", "text", "application"), fieldsOf(id))
            gate.complete(Unit)
            assertEquals(Verdict.FIT, result(id).verdict)
        }
    }

    @Test
    fun s2_ac4_ac32_textOfAWrongLengthIsNotAnalysed() =
        server({ fit }) {
            val id = send(VACANCY)
            result(id)
            val link = "https://example.com/" + "a".repeat(20_000)
            val wrong =
                mapOf(
                    "a".repeat(60) to ErrorCode.TEXT_TOO_SHORT,
                    "a".repeat(20_001) to ErrorCode.TEXT_TOO_LONG,
                    "$VACANCY $link" to ErrorCode.TEXT_TOO_LONG,
                    "a".repeat(300_000) to ErrorCode.TEXT_TOO_LONG,
                )
            for ((text, code) in wrong) {
                post(text).assertError(HttpStatusCode.BadRequest, code)
                put(id, text).assertError(HttpStatusCode.BadRequest, code)
            }
            // A page is loaded only for a new vacancy.
            put(id, "https://example.com/1").assertError(HttpStatusCode.BadRequest, ErrorCode.TEXT_TOO_SHORT)
            assertEquals(1, texts.size)
            assertEquals(VACANCY, read(id).text)
        }

    @Test
    fun brokenBodyIsABadRequest() =
        server({ fit }) {
            for (body in listOf("", "{", "{}", """{"text":null}""", """["text"]""")) {
                client
                    .post("/vacancies") {
                        bearerAuth(TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(body)
                    }.assertError(HttpStatusCode.BadRequest, ErrorCode.BAD_REQUEST)
            }
        }

    /** FR-18: a server that falls on one vacancy must not pay for it after every restart. */
    @Test
    fun ac44_interruptedThreeTimesIsAFailure() {
        lateinit var id: String
        repeat(3) { start ->
            val running = CompletableDeferred<Unit>()
            server({
                running.complete(Unit)
                awaitCancellation()
            }, restart = start > 0) {
                if (start == 0) id = send(VACANCY)
                running.await()
            }
        }
        server({ fit }, restart = true) {
            assertEquals(VacancyStatus.FAILED, result(id).status)
            assertEquals(3, texts.size)
            // The user asks again, and the count begins again.
            assertEquals(HttpStatusCode.Accepted, put(id, VACANCY).status)
            assertEquals(Verdict.FIT, result(id).verdict)
        }
    }

    @Test
    fun s2_ac18_sameSendingTwiceIsOneAnalysis() {
        val gate = CompletableDeferred<Unit>()
        server({ fit.also { gate.await() } }) {
            val key = UUID.randomUUID().toString()
            val ids = coroutineScope { List(8) { async { send(VACANCY, key) } }.awaitAll() }
            gate.complete(Unit)
            val id = ids.distinct().single()
            result(id)
            // The answer got lost, and the app repeats the request after the analysis.
            assertEquals(id, send(VACANCY, key))
            delay(50.milliseconds)
            assertEquals(1, texts.size)
            assertEquals(1, journalOf(id))

            assertNotEquals(id, send(VACANCY, UUID.randomUUID().toString()))
            post(VACANCY, key = "42").assertError(HttpStatusCode.BadRequest, ErrorCode.BAD_REQUEST)
        }
    }

    @Test
    fun s2_ac6_newTextGetsAVerdictInTheSameVacancy() =
        server({ if ("office" in it) stop else Extraction.NotAVacancy(record) }) {
            val id = send("https://jobs.example.com/1 " + "An article about Android. ".repeat(20))
            assertEquals(VacancyStatus.NOT_A_VACANCY, result(id).status)

            assertEquals(HttpStatusCode.Accepted, put(id, "$VACANCY https://other.example.com").status)
            val vacancy = result(id)
            assertEquals(Verdict.STOP, vacancy.verdict)
            assertEquals("https://jobs.example.com/1", vacancy.sourceUrl)
        }

    @Test
    fun finishedTextCanBeAnalysedAgain() =
        server({ fit }) {
            val id = send(VACANCY)
            result(id)
            put(id, VACANCY)
            assertEquals(Verdict.FIT, result(id).verdict)
            assertEquals(2, journalOf(id))
        }

    @Test
    fun ac35_resultOfAReplacedTextIsNotShown() {
        val oldIsRunning = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val new = VACANCY.replace("in the office 2 days a week", "online every day")
        server({
            if (it == new) return@server fit
            oldIsRunning.complete(Unit)
            gate.await()
            stop
        }) {
            val id = send(VACANCY)
            oldIsRunning.await()
            put(id, new)
            assertEquals(Verdict.FIT, result(id).verdict)

            gate.complete(Unit)
            withTimeout(5.seconds) { while (journalOf(id) < 2) delay(10.milliseconds) }
            assertEquals(Verdict.FIT, read(id).verdict)
            assertEquals(new, read(id).text)
        }
    }

    @Test
    fun s2_ac31_sameTextDuringItsAnalysisIsNotRepeated() {
        val gate = CompletableDeferred<Unit>()
        server({ fit.also { gate.await() } }) {
            val id = send(VACANCY)
            repeat(3) { assertEquals(HttpStatusCode.Accepted, put(id, VACANCY).status) }
            gate.complete(Unit)
            result(id)
            delay(50.milliseconds)
            assertEquals(1, texts.size)
            assertEquals(1, journalOf(id))
        }
    }

    @Test
    fun ac36_crashIsAFailureWithoutTheText() {
        val logs =
            logsOf {
                server({ throw IllegalStateException(it) }) {
                    val id = send(VACANCY)
                    assertEquals(VacancyStatus.FAILED, result(id).status)
                    assertEquals(0, journalOf(id))
                }
            }
        assertFalse("bike rental" in logs, logs)
        assertContains(logs, "crashed: java.lang.IllegalStateException")
    }

    /** The LLM has answered, but the database does not take the zero character. */
    @Test
    fun ac18_priceOfAResultThatCannotBeSavedIsInTheJournal() {
        val broken = fit.facts.copy(workMode = fit.facts.workMode.copy(quote = "remote \u0000"))
        server({ fit.copy(facts = broken) }) {
            val id = send(VACANCY)
            assertEquals(VacancyStatus.FAILED, result(id).status)
            assertEquals(1, journalOf(id))
        }
    }

    @Test
    fun ac34_restartFinishesTheAnalysis() {
        lateinit var id: String
        val running = CompletableDeferred<Unit>()
        server({
            running.complete(Unit)
            CompletableDeferred<Extraction>().await()
        }) {
            id = send(VACANCY)
            running.await()
        }
        server({ fit }, restart = true) {
            assertEquals(Verdict.FIT, result(id).verdict)
            assertEquals(1, journalOf(id))
        }
    }

    @Test
    fun ac8_newMinimumRateChangesTheVerdictWithoutTheLlm() {
        fun minimum(amount: Double) = criteria.copy(minRate = MinRate(amount, Currency.PLN, Period.HOUR))
        val rate = RateFact(RateAnswer.STATED, 150.0, 180.0, Currency.PLN, Period.HOUR, "150-180 PLN per hour")
        lateinit var before: Vacancy
        server({ fit.copy(facts = fit.facts.copy(rate = rate)) }, criteria = minimum(130.0)) {
            before = result(send(VACANCY))
            assertEquals(Verdict.FIT, before.verdict)
        }
        server({ stop }, restart = true, criteria = minimum(200.0)) {
            val after = read(before.id)
            assertEquals(Verdict.STOP, after.verdict)
            assertEquals(listOf(Field.RATE), after.stopFactors?.map { it.field })
            assertEquals(before.facts to before.analyzedAt, after.facts to after.analyzedAt)
        }
        server({ stop }, restart = true, criteria = minimum(130.0)) { assertEquals(before, read(before.id)) }
        assertEquals(1, texts.size)
        runBlocking { assertEquals(1, journalOf(before.id)) }
    }

    @Test
    fun onlyFourAnalysesRunAtTheSameTime() {
        val now = AtomicInteger()
        val most = AtomicInteger()
        server({
            most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
            delay(30.milliseconds)
            now.decrementAndGet()
            fit
        }) {
            List(12) { send(VACANCY) }.forEach { assertEquals(VacancyStatus.DONE, result(it).status) }
            assertEquals(4, most.get())
        }
    }

    /** The database refuses `\u0000`, and half of an emoji breaks UTF-8. */
    @Test
    fun strangeCharactersDoNotBreakTheIntake() =
        server({ fit }) {
            val vacancy = result(send("$VACANCY \u0000 \ud83d 🚲 zażółć"))
            assertEquals(vacancy.text, texts.single())
            assertContains(vacancy.text.orEmpty(), "🚲 zażółć")
        }

    @Test
    fun unknownVacancyIsNotFound() =
        server({ fit }) {
            for (id in listOf(UUID.randomUUID().toString(), "v_1", "1%00")) {
                get(id).assertError(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
                put(id, VACANCY).assertError(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            }
            assertNull(texts.peek())
        }
}

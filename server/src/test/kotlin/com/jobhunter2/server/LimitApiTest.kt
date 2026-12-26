package com.jobhunter2.server

import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.PageProblem
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancyText
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.pages.LoadedPage
import com.jobhunter2.server.db.LIMIT_LOCK
import com.jobhunter2.server.db.TestDatabase
import com.jobhunter2.server.db.VacancyStore
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.CountDownLatch
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.time.Duration.Companion.milliseconds

/** FR-19 and FR-20 of `docs/specs/001-vacancy-analysis.md`. One analysis costs $0.017 here. */
class LimitApiTest : VacancyApiCase() {
    private val page = LoadedPage(VACANCY, null, "jobs.example.com", 50_000, 420)
    private val refusal = LoadedPage(null, PageProblem.BLOCKED, "jobs.example.com", 0, 80)
    private val key = UUID.randomUUID().toString()

    /** The limit counts the whole database, so every test begins with an empty one. */
    @BeforeTest
    fun clean() = runBlocking { TestDatabase.clean() }

    @Test
    fun ac38_strangerSpendsNothing() =
        server({ fit }) {
            client
                .post("/vacancies") {
                    contentType(ContentType.Application.Json)
                    setBody(Json.encodeToString(VacancyText(VACANCY)))
                }.assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
            assertEquals("0", ask("select count(*) from vacancies"))
            assertEquals(0, texts.size)
        }

    @Test
    fun ac40_ac41_afterTheLimitOnlyFreeThingsWork() {
        val ready = "https://jobs.example.com/ready"
        val refused = "https://jobs.example.com/refused"
        server({ fit }, { if (it == refused) refusal else page }) {
            val first = result(send(VACANCY, key))
            val byLink = result(send(ready))
            val blocked = result(send(refused))
            val rows = ask("select count(*) from vacancies")
            val calls = texts.size to links.size

            val logs =
                logsOf {
                    // $0.034 is spent, and one more analysis would need $0.054.
                    server({ stop }, { page }, store = storeWith("0.053")) {
                        post("$VACANCY And more.").assertLimit()
                        post("https://jobs.example.com/new").assertLimit()
                        post(refused).assertLimit()
                        put(first.id, "$VACANCY And more.").assertLimit()

                        assertEquals(listOf(first, byLink, blocked), listOf(first, byLink, blocked).map { read(it.id) })
                        assertEquals(HttpStatusCode.OK, post(ready).status)
                        assertEquals(first.id, send(VACANCY, key))
                    }
                }

            assertEquals(rows, ask("select count(*) from vacancies"))
            assertEquals(calls, texts.size to links.size)
            assertContains(
                logs,
                "The daily limit is reached: 0.034000 of 0.053 USD, with the new one 1 analyses and 0 comparisons run",
            )
            assertFalse("bike rental" in logs, logs)
            server({ stop }, store = storeWith("0.054")) { assertEquals(Verdict.STOP, result(send(VACANCY)).verdict) }
        }
    }

    @Test
    fun ac42_manyVacanciesAtOnceDoNotPassTogether() {
        val gate = CompletableDeferred<Unit>()
        server({ fit.also { gate.await() } }, store = storeWith("0.10")) {
            val answers = coroutineScope { List(20) { async { post("$VACANCY Number $it.").status } }.awaitAll() }
            assertEquals(
                mapOf(HttpStatusCode.Accepted to 5, HttpStatusCode.TooManyRequests to 15),
                answers.groupingBy { it }.eachCount(),
            )
            assertEquals("5", ask("select count(*) from vacancies"))
            gate.complete(Unit)
        }
    }

    /** Another request has written its vacancy but has not finished: this one waits and then counts it. */
    @Test
    fun ac42_checksOfTheLimitGoOneAfterAnother() {
        val written = CompletableDeferred<Unit>()
        val finish = CountDownLatch(1)
        server({ fit }, store = storeWith("0.03")) {
            coroutineScope {
                launch {
                    TestDatabase.database.transaction {
                        it.createStatement().execute(
                            "insert into vacancies (account_id, text) values ('${TestDatabase.account}', 'text'); " +
                                "select pg_advisory_xact_lock($LIMIT_LOCK)",
                        )
                        written.complete(Unit)
                        finish.await()
                    }
                }
                written.await()
                val answer = async { post(VACANCY) }
                delay(200.milliseconds)
                finish.countDown()
                answer.await().assertLimit()
            }
        }
    }

    @Test
    fun ac43_everyDayBeginsWithNothingSpent() =
        server({ fit }, store = storeWith("0.03")) {
            result(send(VACANCY))
            val today = "date_trunc('day', now(), 'UTC')"
            change("update llm_runs set finished_at = $today")
            post(VACANCY).assertLimit()
            change("update llm_runs set finished_at = $today - interval '1 millisecond'")
            assertEquals(Verdict.FIT, result(send(VACANCY)).verdict)
        }

    @Test
    fun analysisWithoutAnAnswerCostsTheAverage() {
        fun failure(reason: FailureReason) =
            Extraction.Failed(reason, record.copy(inputTokens = 0, outputTokens = 0, costUsd = 0.0, error = reason))
        var reason = FailureReason.UNAVAILABLE
        server({ failure(reason) }, store = storeWith("0.03")) {
            assertEquals(VacancyStatus.FAILED, result(send(VACANCY)).status)
            // The provider was not reached, so this was free.
            reason = FailureReason.TIMEOUT
            assertEquals(VacancyStatus.FAILED, result(send(VACANCY)).status)
            post(VACANCY).assertLimit()
        }
    }

    @Test
    fun zeroStopsAllPaidWork() = server({ fit }, store = storeWith("0")) { post(VACANCY).assertLimit() }

    private fun storeWith(limitUsd: String) = VacancyStore(TestDatabase.database, BigDecimal(limitUsd))

    private suspend fun HttpResponse.assertLimit() =
        assertError(HttpStatusCode.TooManyRequests, ErrorCode.LIMIT_REACHED)

    private suspend fun change(sql: String) {
        TestDatabase.database.transaction { it.createStatement().executeUpdate(sql) }
    }
}

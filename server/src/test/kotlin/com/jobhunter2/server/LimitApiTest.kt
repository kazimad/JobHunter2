package com.jobhunter2.server

import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.ApiError
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.NoMatchReason
import com.jobhunter2.api.PageProblem
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancyText
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.pages.LoadedPage
import com.jobhunter2.server.db.DailyLimits
import com.jobhunter2.server.db.LIMIT_LOCK
import com.jobhunter2.server.db.SessionKey
import com.jobhunter2.server.db.TestDatabase
import com.jobhunter2.server.db.VacancyStore
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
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
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * FR-19 and FR-20 of `docs/specs/001-vacancy-analysis.md`, and FR-24…FR-27 of `docs/specs/005-sign-in-and-limits.md`.
 * One analysis costs $0.017 here.
 */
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
                "The daily limit is reached: with the new work 0.054000 of 0.053 USD together, 0.054000 of 0.053 USD for this person",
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

    @Test
    fun s005_ac26_onePersonDoesNotSpendTheMoneyOfOthers() =
        server({ fit }, cv = "CV", store = storeWith("1", perPerson = "0.03")) {
            signInSecond()
            val vacancy = result(send(VACANCY))
            // The analysis is saved, but a comparison would be too much for this person.
            assertEquals(NoMatchReason.LIMIT_REACHED to nextDay(), vacancy.cvMatch?.run { reason to limitOpensAt })
            post(VACANCY).assertLimit()
            put(vacancy.id, "$VACANCY And more.").assertLimit()
            assertEquals(vacancy, read(vacancy.id))
            assertEquals(1, texts.size)

            assertEquals(HttpStatusCode.Accepted, sendAsSecond().status)
            sendAsSecond().assertLimit()
        }

    @Test
    fun s005_ac27_commonLimitStopsAPersonWhoHasSpentNothing() =
        server({ fit }, store = storeWith("0.03", perPerson = "1")) {
            signInSecond()
            result(send(VACANCY))
            sendAsSecond().assertLimit()
            assertEquals(1, texts.size)
            assertEquals("1", ask("select count(*) from vacancies"))
        }

    @Test
    fun s005_ac26_manyVacanciesOfTwoPeopleAtOnce() {
        val gate = CompletableDeferred<Unit>()
        server({ fit.also { gate.await() } }, store = storeWith("0.14", perPerson = "0.10")) {
            signInSecond()
            // Everybody has money for five, but together there is money for seven.
            val answers =
                coroutineScope {
                    List(20) { async { if (it % 2 == 0) post("$VACANCY Number $it.") else sendAsSecond() } }.awaitAll()
                }
            assertEquals(7, answers.count { it.status == HttpStatusCode.Accepted })
            assertEquals("7", ask("select count(*) from vacancies"))
            val most = ask("select max(n) from (select count(*) n from vacancies group by account_id) t")!!.toInt()
            assertTrue(most <= 5, "$most")
            gate.complete(Unit)
        }
    }

    /** The deletion gives a new limit to the person, but not to the server. */
    @Test
    fun s005_ac29_deletionDoesNotGiveMoneyBack() =
        server({ fit }, store = storeWith("0.04", perPerson = "0.03")) {
            result(send(VACANCY))
            post(VACANCY).assertLimit()
            deleteEverythingAndComeBack()
            // $0.017 is spent together, and one more analysis needs $0.037.
            result(send(VACANCY))
            assertEquals("0.034000", ask("select sum(cost_usd) from llm_runs"))
            deleteEverythingAndComeBack()
            post(VACANCY).assertLimit()
        }

    private suspend fun ApplicationTestBuilder.deleteEverythingAndComeBack() {
        assertEquals(HttpStatusCode.NoContent, call(HttpMethod.Delete, "/profile").status)
        TestDatabase.signIn(TestDatabase.account, SessionKey(TOKEN))
    }

    private suspend fun ApplicationTestBuilder.sendAsSecond(): HttpResponse =
        call(HttpMethod.Post, "/vacancies", Json.encodeToString(VacancyText(VACANCY)), SECOND)

    private fun storeWith(limitUsd: String, perPerson: String = limitUsd) =
        VacancyStore(TestDatabase.database, DailyLimits(BigDecimal(limitUsd), BigDecimal(perPerson)))

    private suspend fun HttpResponse.assertLimit() {
        assertError(HttpStatusCode.TooManyRequests, ErrorCode.LIMIT_REACHED)
        assertEquals(nextDay(), Json.decodeFromString<ApiError>(bodyAsText()).opensAt)
    }

    private suspend fun change(sql: String) {
        TestDatabase.database.transaction { it.createStatement().executeUpdate(sql) }
    }
}

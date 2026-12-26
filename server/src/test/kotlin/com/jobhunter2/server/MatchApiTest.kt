package com.jobhunter2.server

import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.analysis.Requirement
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.CvMatch
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.NoMatchReason
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.extraction.CvMatcher
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.Matching
import com.jobhunter2.server.db.DailyLimits
import com.jobhunter2.server.db.MatchStore
import com.jobhunter2.server.db.TestDatabase
import com.jobhunter2.server.db.VacancyStore
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.math.BigDecimal
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Test names start with the acceptance criterion from `docs/specs/006-cv-match.md`.
 * One analysis costs $0.017 here and one comparison $0.03.
 */
class MatchApiTest : VacancyApiCase() {
    private val matchRecord = LlmRecord("model-1", "match-1", 1, 7_000, 1_600, 0.03, 9_000)
    private val kotlin =
        Requirement(Importance.MUST, MatchAnswer.HAVE, "Android client", "Kotlin since 2019", "Own the Android client")
    private val team = Requirement(Importance.MUST, MatchAnswer.PARTIAL, "team of five", "a team of four")
    private val ble = Requirement(Importance.NICE, MatchAnswer.MISSING, "bike rental")
    private val done = Matching.Done(listOf(team, kotlin, ble), matchRecord)
    private val failed =
        Matching.Failed(FailureReason.UNAVAILABLE, matchRecord.copy(costUsd = 0.0, error = FailureReason.UNAVAILABLE))

    /** The tests count money and rows. */
    @BeforeTest
    fun clean() = runBlocking { TestDatabase.clean() }

    @Test
    fun ac1_ac32_comparisonFollowsTheVerdictByItself() {
        val gate = CompletableDeferred<Unit>()
        server({ fit }, cv = CV, match = { _, _ -> done.also { gate.await() } }) {
            val id = send(VACANCY)
            val vacancy = result(id)
            assertEquals(Verdict.FIT, vacancy.verdict)
            assertEquals(CvMatch(MatchStatus.PROCESSING), vacancy.cvMatch)

            gate.complete(Unit)
            val match = match(id)
            assertEquals(MatchStatus.DONE to false, match.status to match.outdated)
            assertEquals(done.requirements, match.requirements)
            assertNotNull(match.matchedAt)
            assertEquals(listOf(VACANCY to CV), matched.toList())
            assertEquals(1, texts.size)
            assertEquals(
                "facts facts-1 0.017000, cv_match match-1 0.030000",
                ask(
                    "select string_agg(concat_ws(' ', kind, prompt_version, cost_usd), ', ' order by id) from llm_runs",
                ),
            )
        }
    }

    @Test
    fun ac2_ac3_stoppedVacancyIsComparedOnlyOnRequest() =
        server({ stop }, cv = CV, match = { _, _ -> done }) {
            val id = send(VACANCY)
            assertEquals(CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.STOP_FACTOR), result(id).cvMatch)
            assertEquals(0, matched.size)

            compare(id).assertAccepted()
            assertEquals(MatchStatus.DONE, match(id).status)
            assertEquals(Verdict.STOP, read(id).verdict)
        }

    @Test
    fun ac4_withoutACvThereIsNothingToCompare() =
        server({ fit }) {
            val id = send(VACANCY)
            assertEquals(CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.NO_CV), result(id).cvMatch)
            compare(id).assertError(HttpStatusCode.BadRequest, ErrorCode.NO_CV)
            assertEquals(0, matched.size)
        }

    @Test
    fun ac5_newProfileStartsNoComparisons() =
        server({ fit }, cv = CV, match = { _, _ -> done }) {
            val ids = List(20) { send("$VACANCY Number $it.") }
            ids.forEach {
                result(it)
                match(it)
            }
            assertEquals(20 to 20, texts.size to matched.size)

            save(Json.encodeToString(criteria.copy(workModes = setOf(WorkMode.OFFICE))), cv = null)
            save(criteria = null, cv = "$CV Go.")
            delay(100.milliseconds)
            assertEquals(20 to 20, texts.size to matched.size)
            assertEquals(setOf(MatchStatus.DONE to true), ids.map { match(it).run { status to outdated } }.toSet())
        }

    @Test
    fun ac6_withoutCriteriaTheComparisonWaitsForTheButton() =
        server({ fit }, criteria = null, cv = CV, match = { _, _ -> done }) {
            val id = send(VACANCY)
            assertEquals(CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.NO_CRITERIA), result(id).cvMatch)
            compare(id).assertAccepted()
            assertEquals(MatchStatus.DONE, match(id).status)
            assertNull(read(id).verdict)
        }

    @Test
    fun ac10_emptyListIsAResult() =
        server({ fit }, cv = CV, match = { _, _ -> done.copy(requirements = emptyList()) }) {
            val id = send(VACANCY)
            result(id)
            assertEquals(MatchStatus.DONE to emptyList(), match(id).run { status to requirements })
        }

    @Test
    fun ac18_ac21_newCriteriaDoNotTouchTheComparison() =
        server({ fit }, cv = CV, match = { _, _ -> done }) {
            val id = send(VACANCY)
            result(id)
            val before = match(id)
            save(Json.encodeToString(criteria.copy(workModes = setOf(WorkMode.OFFICE))), cv = null)
            assertEquals(Verdict.STOP, read(id).verdict)
            assertEquals(before, read(id).cvMatch)
        }

    @Test
    fun ac22_newCvTakesItsLostWordsOutOfTheComparison() =
        server({ fit }, cv = CV, match = { _, _ -> done }) {
            val id = send(VACANCY)
            result(id)
            val before = match(id)
            // The same text is not a change.
            save(criteria = null, cv = CV)
            assertEquals(before, read(id).cvMatch)

            save(criteria = null, cv = "Kotlin since 2019. Worked alone.")
            val after = match(id)
            assertEquals(
                before.copy(outdated = true, requirements = listOf(team.copy(cvQuote = null), kotlin, ble)),
                after,
            )
            assertEquals("0", ask("select count(*) from cv_matches where requirements::text like '%team of four%'"))

            compare(id).assertAccepted()
            assertEquals(false to 2, match(id).outdated to matched.size)
            assertContains(matched.last().second, "Worked alone")
        }

    @Test
    fun ac23_deletedCvDeletesTheComparisons() =
        server({ fit }, cv = CV, match = { _, _ -> done }) {
            val id = send(VACANCY)
            result(id)
            match(id)
            save(criteria = null, cv = "")
            assertEquals("0", ask("select count(*) from cv_matches"))
            assertEquals(CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.NO_CV), read(id).cvMatch)

            save(criteria = null, cv = CV)
            assertEquals(CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.NOT_REQUESTED), read(id).cvMatch)
        }

    @Test
    fun ac24_newTextIsComparedAgain() =
        server({ fit }, cv = CV, match = { text, _ -> if ("Second" in text) done.copy(listOf(ble)) else done }) {
            val id = send(VACANCY)
            result(id)
            match(id)
            put(id, "$VACANCY Second.")
            result(id)
            assertEquals(listOf(ble), match(id).requirements)
            assertEquals(2, matched.size)
        }

    @Test
    fun ac25_cvThatChangedDuringTheComparison() {
        val running = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        server({ fit }, cv = CV, match = { _, _ ->
            running.complete(Unit)
            gate.await()
            done
        }) {
            val id = send(VACANCY)
            result(id)
            running.await()
            save(criteria = null, cv = "Kotlin since 2019. Worked alone.")
            gate.complete(Unit)
            val match = match(id)
            assertEquals(MatchStatus.DONE to true, match.status to match.outdated)
            assertEquals(listOf(null, "Kotlin since 2019", null), match.requirements?.map { it.cvQuote })
        }
    }

    @Test
    fun ac26_cvOrVacancyDeletedDuringTheComparison() {
        val deletions: List<suspend ApplicationTestBuilder.(String) -> Unit> =
            listOf(
                { save(criteria = null, cv = "") },
                { assertEquals(HttpStatusCode.NoContent, call(HttpMethod.Delete, "/vacancies/$it").status) },
                { assertEquals(HttpStatusCode.NoContent, call(HttpMethod.Delete, "/profile").status) },
            )
        for (delete in deletions) {
            clean()
            val running = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            server({ fit }, cv = CV, match = { _, _ ->
                running.complete(Unit)
                gate.await()
                done
            }) {
                val id = send(VACANCY)
                result(id)
                running.await()
                delete(id)
                gate.complete(Unit)
                waitForPaidMatches(1)
                assertEquals("0", ask("select count(*) from cv_matches"))
            }
        }
    }

    /** The old and the new comparison are about the same vacancy. The old one ends last and must not win. */
    @Test
    fun ac26_textReplacedDuringTheComparison() {
        val running = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        server({ fit }, cv = CV, match = { text, _ ->
            if ("Second" in text) return@server done.copy(listOf(ble))
            running.complete(Unit)
            gate.await()
            done
        }) {
            val id = send(VACANCY)
            result(id)
            running.await()
            put(id, "$VACANCY Second.")
            result(id)
            assertEquals(listOf(ble), match(id).requirements)
            gate.complete(Unit)
            waitForPaidMatches(2)
            assertEquals(listOf(ble), match(id).requirements)
        }
    }

    @Test
    fun ac27_failureLeavesTheVerdictAndCanBeRepeated() {
        var answer: Matching = failed
        server({ fit }, cv = CV, match = { _, _ -> answer }) {
            val id = send(VACANCY)
            result(id)
            assertEquals(CvMatch(MatchStatus.FAILED), match(id))
            assertEquals(VacancyStatus.DONE to Verdict.FIT, read(id).run { status to verdict })

            answer = done
            compare(id).assertAccepted()
            assertEquals(done.requirements, match(id).requirements)
        }
    }

    @Test
    fun ac28_restartFinishesTheComparison() {
        lateinit var id: String
        val running = CompletableDeferred<Unit>()
        server({ fit }, cv = CV, match = { _, _ ->
            running.complete(Unit)
            awaitCancellation()
        }) {
            id = send(VACANCY)
            running.await()
        }
        server({ fit }, restart = true, cv = CV, match = { _, _ -> done }) {
            assertEquals(MatchStatus.DONE, match(id).status)
            assertEquals(1, texts.size)
        }
    }

    @Test
    fun ac28_comparisonThatKillsTheServerIsNotRepeatedForever() {
        lateinit var id: String
        repeat(4) { start ->
            val running = CompletableDeferred<Unit>()
            server({ fit }, restart = true, cv = CV, match = { _, _ ->
                running.complete(Unit)
                awaitCancellation()
            }) {
                if (start == 0) id = send(VACANCY)
                if (start < 3) running.await() else assertEquals(MatchStatus.FAILED, match(id).status)
            }
        }
        assertEquals(3, matched.size)
    }

    @Test
    fun ac29_analysisFitsIntoTheLimitAndTheComparisonDoesNot() {
        // $0.017 for the analysis, and the comparison may cost $0.04.
        server({ fit }, cv = CV, limitUsd = "0.056", match = { _, _ -> done }) {
            val id = send(VACANCY)
            val vacancy = result(id)
            assertEquals(Verdict.FIT, vacancy.verdict)
            // Spec 005, FR-26.
            val limitReached =
                CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.LIMIT_REACHED, limitOpensAt = nextDay())
            assertEquals(limitReached, vacancy.cvMatch)
            compare(id).assertError(HttpStatusCode.TooManyRequests, ErrorCode.LIMIT_REACHED)
            assertEquals(limitReached, read(id).cvMatch)

            // Tomorrow the limit is not the reason any more, and the button works.
            change("update cv_matches set limit_reached_at = limit_reached_at - interval '1 day'")
            change("update llm_runs set finished_at = finished_at - interval '1 day'")
            assertEquals(CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.NOT_REQUESTED), read(id).cvMatch)
            compare(id).assertAccepted()
            assertEquals(MatchStatus.DONE, match(id).status)
        }
    }

    @Test
    fun ac29_moneyIsEnoughForBoth() =
        server({ fit }, cv = CV, limitUsd = "0.057", match = { _, _ -> done }) {
            val id = send(VACANCY)
            result(id)
            assertEquals(MatchStatus.DONE, match(id).status)
        }

    @Test
    fun ac30_limitLeavesThePreviousComparison() =
        server({ fit }, cv = CV, limitUsd = "0.06", match = { _, _ -> done }) {
            val id = send(VACANCY)
            result(id)
            match(id)
            save(criteria = null, cv = "$CV Go.")
            val before = match(id)
            compare(id).assertError(HttpStatusCode.TooManyRequests, ErrorCode.LIMIT_REACHED)
            assertEquals(before, match(id))
            assertEquals(MatchStatus.DONE to true, before.status to before.outdated)
        }

    /** A running comparison keeps its money, so other work does not take it. */
    @Test
    fun runningComparisonIsCountedInTheLimit() {
        val gate = CompletableDeferred<Unit>()
        // $0.017 is spent, $0.04 is reserved, and another analysis needs $0.02.
        server({ fit }, cv = CV, limitUsd = "0.076", match = { _, _ -> done.also { gate.await() } }) {
            val id = send(VACANCY)
            result(id)
            post("$VACANCY Second.").assertError(HttpStatusCode.TooManyRequests, ErrorCode.LIMIT_REACHED)
            gate.complete(Unit)
            match(id)
            assertEquals(HttpStatusCode.Accepted, post("$VACANCY Second.").status)
        }
    }

    @Test
    fun ac31_repeatedRequestCostsNothing() {
        val gate = CompletableDeferred<Unit>()
        server({ stop }, cv = CV, match = { _, _ -> done.also { gate.await() } }) {
            val id = send(VACANCY)
            result(id)
            coroutineScope { List(8) { async { compare(id) } }.awaitAll() }.forEach { it.assertAccepted() }
            gate.complete(Unit)
            match(id)
            compare(id).assertAccepted()
            delay(50.milliseconds)
            assertEquals(1, matched.size)
            assertEquals(MatchStatus.DONE, read(id).cvMatch?.status)
        }
    }

    @Test
    fun ac33_nobodySeesPiecesOfTheCvInErrorsAndLogs() {
        val broken = done.copy(requirements = listOf(kotlin.copy(vacancyQuote = "Android client \u0000")))
        val logs =
            logsOf {
                server({ fit }, cv = CV, match = { text, cv -> throw IllegalStateException("$text $cv") }) {
                    val id = send(VACANCY)
                    result(id)
                    assertEquals(CvMatch(MatchStatus.FAILED), match(id))
                }
                // The database does not take the zero character, and its message quotes the row.
                server({ fit }, cv = CV, match = { _, _ -> broken }) {
                    val id = send(VACANCY)
                    result(id)
                    assertEquals(CvMatch(MatchStatus.FAILED), match(id))
                    // The LLM has answered, so the money is spent (FR-26).
                    assertEquals("0.030000", ask("select sum(cost_usd) from llm_runs where kind = 'cv_match'"))
                }
                server({ fit }, cv = CV, match = { _, _ -> done }) {
                    val id = send(VACANCY)
                    result(id)
                    match(id)
                }
            }
        assertContains(logs, "crashed: java.lang.IllegalStateException")
        assertContains(logs, "crashed: org.postgresql.util.PSQLException")
        assertContains(logs, "DONE, 1 calls, \$0.03, 9000 ms")
        for (secret in listOf("Kotlin since", "team of", "bike rental")) {
            assertFalse(secret in logs, logs)
            assertFalse(secret in TestDatabase.logs, secret)
        }
    }

    /** The whole way with a real [CvMatcher]. The words of the model that are not quotes have no place in the answer. */
    @Test
    fun ac40_answerHoldsOnlyQuotesAndValuesFromClosedLists() {
        val llm =
            FakeLlm(
                """
                {"requirements":[
                  {"vacancy_quote":"own the Android client","importance":"must","cv_quote":"Kotlin since 2019","answer":"have"},
                  {"vacancy_quote":"bike rental","importance":"nice","cv_quote":"","answer":"missing"}]}
                """,
            )
        server({ fit }, cv = CV, match = CvMatcher(llm)::match) {
            val id = send(VACANCY)
            result(id)
            match(id)
            val match =
                Json
                    .parseToJsonElement(get(id).bodyAsText())
                    .jsonObject
                    .getValue("cv_match")
                    .jsonObject
            assertEquals(setOf("status", "outdated", "matched_at", "requirements"), match.keys)
            val all = match.getValue("requirements").jsonArray.map { it.jsonObject }
            // The phrases are pieces of the vacancy too.
            for (phrase in all.mapNotNull { it["vacancy_phrase"] }) {
                assertContains(
                    VACANCY,
                    phrase.jsonPrimitive.content,
                )
            }
            val rows = all.map { it - "unverified" - "vacancy_phrase" }
            assertEquals(
                listOf(
                    row("must", "have", "own the Android client", "Kotlin since 2019"),
                    row("nice", "missing", "bike rental", null),
                ),
                rows.map { JsonObject(it) },
            )
        }
    }

    @Test
    fun ac41_failureLeavesThePreviousListVisible() {
        val gate = CompletableDeferred<Unit>()
        server({ fit }, cv = CV, match = { _, cv -> if ("Go" in cv) failed.also { gate.await() } else done }) {
            val id = send(VACANCY)
            result(id)
            match(id)
            save(criteria = null, cv = "$CV Go.")
            compare(id).assertAccepted()
            val running = read(id).cvMatch
            assertEquals(MatchStatus.PROCESSING to true, running?.run { status to outdated })
            assertEquals(done.requirements, running?.requirements)

            gate.complete(Unit)
            val after = match(id)
            assertEquals(MatchStatus.FAILED to true, after.status to after.outdated)
            assertEquals(done.requirements, after.requirements)
            // It is out of date, so a new request is not "already done".
            compare(id).assertAccepted()
            match(id)
            assertEquals(3, matched.size)
        }
    }

    @Test
    fun ac42_comparisonWithoutAnAnswerCostsTheAverage() {
        val timeout = matchRecord.copy(costUsd = 0.0, error = FailureReason.TIMEOUT)
        // $0.017 and $0.04 are spent, and an analysis needs $0.02.
        for ((limit, status) in listOf("0.076" to HttpStatusCode.TooManyRequests, "0.077" to HttpStatusCode.Accepted)) {
            clean()
            server({ fit }, cv = CV, limitUsd = limit, match = { _, _ ->
                Matching.Failed(FailureReason.TIMEOUT, timeout)
            }) {
                val id = send(VACANCY)
                result(id)
                match(id)
                assertEquals(status, post("$VACANCY Second.").status, limit)
            }
        }
    }

    @Test
    fun onlyAnAnalysedVacancyCanBeCompared() {
        val gate = CompletableDeferred<Unit>()
        server({
            if ("Second" in it) Extraction.NotAVacancy(record) else fit.also { gate.await() }
        }, cv = CV, match = { _, _ -> done }) {
            val running = send(VACANCY)
            compare(running).assertError(HttpStatusCode.BadRequest, ErrorCode.NOT_ANALYZED)
            assertNull(read(running).cvMatch)

            val article = send("$VACANCY Second.")
            result(article)
            compare(article).assertError(HttpStatusCode.BadRequest, ErrorCode.NOT_ANALYZED)
            assertNull(read(article).cvMatch)

            for (id in listOf(UUID.randomUUID().toString(), "v_1")) {
                compare(id).assertError(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            }
            gate.complete(Unit)
            result(running)
            match(running)
        }
    }

    private fun server(
        extract: suspend (String) -> Extraction,
        cv: String?,
        limitUsd: String,
        match: suspend (String, String) -> Matching,
        test: suspend ApplicationTestBuilder.() -> Unit,
    ) = server(
        extract,
        store = VacancyStore(TestDatabase.database, DailyLimits(BigDecimal(limitUsd))),
        matches = MatchStore(TestDatabase.database, DailyLimits(BigDecimal(limitUsd))),
        cv = cv,
        match = match,
        test = test,
    )

    private suspend fun ApplicationTestBuilder.compare(id: String): HttpResponse =
        call(HttpMethod.Post, "/vacancies/$id/cv-match")

    private suspend fun HttpResponse.assertAccepted() {
        assertEquals(HttpStatusCode.Accepted to "", status to bodyAsText())
    }

    /** Asks until the comparison ends, as the app does. */
    private suspend fun ApplicationTestBuilder.match(id: String): CvMatch =
        withTimeout(5.seconds) {
            var match = read(id).cvMatch
            while (match == null || match.status == MatchStatus.PROCESSING) {
                delay(10.milliseconds)
                match = read(id).cvMatch
            }
            match
        }

    /** Null changes nothing, and an empty [cv] deletes it. */
    private suspend fun ApplicationTestBuilder.save(criteria: String?, cv: String?) {
        val body =
            buildJsonObject {
                criteria?.let { put("criteria", Json.parseToJsonElement(it)) }
                cv?.let { put("cv", if (it.isEmpty()) JsonNull else JsonPrimitive(it)) }
            }
        assertEquals(HttpStatusCode.OK, call(HttpMethod.Put, "/profile", body.toString()).status)
    }

    private suspend fun waitForPaidMatches(count: Int) {
        withTimeout(5.seconds) {
            while (ask("select count(*) from llm_runs where kind = 'cv_match'") != "$count") delay(10.milliseconds)
        }
        // Whatever the server still does with the result, it does now.
        delay(50.milliseconds)
    }

    private suspend fun change(sql: String) {
        assertNotEquals(0, TestDatabase.database.transaction { it.createStatement().executeUpdate(sql) })
    }

    private fun row(importance: String, answer: String, vacancyQuote: String, cvQuote: String?) =
        buildJsonObject {
            put("importance", importance)
            put("answer", answer)
            put("vacancy_quote", vacancyQuote)
            cvQuote?.let { put("cv_quote", it) }
        }

    private companion object {
        /** Invented. */
        const val CV = "Android developer. Kotlin since 2019. Worked in a team of four."
    }
}

package com.jobhunter2.server

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.MinRate
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.RateAnswer
import com.jobhunter2.analysis.RateFact
import com.jobhunter2.analysis.StopFactor
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.Change
import com.jobhunter2.api.ContactKind
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.Profile
import com.jobhunter2.api.ProfileUpdate
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.pages.LoadedPage
import com.jobhunter2.rules.evaluate
import com.jobhunter2.server.db.DailyLimits
import com.jobhunter2.server.db.ProfileStore
import com.jobhunter2.server.db.SessionKey
import com.jobhunter2.server.db.TestDatabase
import com.jobhunter2.server.db.VacancyStore
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** Test names start with the acceptance criterion from `docs/specs/004-profile-and-criteria.md`. */
class ProfileApiTest : VacancyApiCase() {
    /** The tests count changed verdicts, so they need a database of their own. */
    @BeforeTest
    fun clean() = runBlocking { TestDatabase.clean() }

    @Test
    fun ac1_ac30_profileComesBackAsItWasSaved() =
        server({ fit }, criteria = null) {
            call(HttpMethod.Get, "/profile").assertError(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            val saved = save("""{"criteria":$ALL_CRITERIA,"cv":"Android developer, Kraków"}""")
            assertEquals(0 to emptyList(), saved.changedVerdicts to saved.removedFromCv)
            assertEquals(saved.copy(changedVerdicts = null, removedFromCv = null), profile())
            assertEquals(Json.decodeFromString<Criteria>(ALL_CRITERIA), profile().criteria)
            assertEquals("Android developer, Kraków", profile().cv)
            assertEquals(
                setOf("criteria", "cv", "updated_at"),
                Json.parseToJsonElement(call(HttpMethod.Get, "/profile").bodyAsText()).jsonObject.keys,
            )
        }

    @Test
    fun ac3_ac4_firstCriteriaGiveVerdictsWithoutTheLlm() =
        server({ if ("office only" in it) stop else fit }, criteria = null) {
            val ids = listOf(send(VACANCY), send("$VACANCY office only"))
            for (id in ids) {
                val vacancy = result(id)
                assertEquals(VacancyStatus.DONE, vacancy.status)
                assertNotNull(vacancy.facts)
                assertEquals(null to null, vacancy.verdict to vacancy.questions)
            }
            assertEquals(2, save(criteria).changedVerdicts)
            assertEquals(listOf(Verdict.FIT, Verdict.STOP), ids.map { read(it).verdict })
            assertEquals(2, texts.size)
        }

    @Test
    fun ac5_ac6_ac9_newMinimumRate() =
        server({ text -> withRate(text.substringAfterLast(' ').toDouble()) }, criteria = minimum(100.0)) {
            val ids = listOf(110, 120, 130, 140, 150).map { send("$VACANCY Rate: $it") }
            ids.forEach { assertEquals(Verdict.FIT, result(it).verdict) }
            val body = """{"status":"applied","next_step_on":"2027-01-01","note":"note"}"""
            assertEquals(HttpStatusCode.OK, call(HttpMethod.Patch, "/applications/${ids[0]}", body).status)
            val application = read(ids[0]).application

            assertEquals(2, save(minimum(125.0)).changedVerdicts)
            assertEquals(
                listOf(Verdict.STOP, Verdict.STOP, Verdict.FIT, Verdict.FIT, Verdict.FIT),
                ids.map { read(it).verdict },
            )
            assertEquals(0, save(minimum(125.0)).changedVerdicts)
            // Another number in the same stop factor is not another verdict.
            assertEquals(0, save(minimum(126.0)).changedVerdicts)
            assertEquals(listOf("126", "PLN", "hour"), read(ids[0]).stopFactors?.single()?.criterion)
            assertEquals(application, read(ids[0]).application)
            assertEquals("1", ask("select count(*) from status_changes"))
            assertEquals(5, texts.size)
        }

    /** FR-7: the third verdict breaks, so the first two and the criteria must return. */
    @Test
    fun ac7_brokenRecalculationChangesNothing() {
        var calls = 0
        val broken =
            ProfileStore(TestDatabase.database) { facts, criteria ->
                if (++calls ==
                    3
                ) {
                    evaluate(facts, criteria).copy(questions = emptyList(), stopFactors = BROKEN)
                } else {
                    evaluate(facts, criteria)
                }
            }
        server({ withRate(110.0) }, criteria = minimum(100.0), profiles = broken) {
            val ids = List(3) { send("$VACANCY $it") }
            val before = ids.map { result(it) }
            put(minimum(125.0)).assertError(HttpStatusCode.InternalServerError, ErrorCode.INTERNAL_ERROR)
            assertEquals(3, calls)
            assertEquals(before, ids.map { read(it) })
            assertEquals(minimum(100.0), profile().criteria)
        }
    }

    /** FR-8: the analysis has read the old criteria, but has not saved its verdict yet. */
    @Test
    fun ac8_analysisThatEndsDuringTheSaving() {
        val isComputing = CountDownLatch(1)
        val gate = CountDownLatch(1)
        val slow =
            VacancyStore(TestDatabase.database, NO_LIMIT) { facts, criteria ->
                isComputing.countDown()
                gate.await(5, TimeUnit.SECONDS)
                evaluate(facts, criteria)
            }
        server({ withRate(110.0) }, criteria = minimum(100.0), store = slow) {
            val id = send(VACANCY)
            waitFor(isComputing)
            coroutineScope {
                val saving = async(Dispatchers.IO) { save(minimum(125.0)) }
                delay(300.milliseconds)
                assertFalse(saving.isCompleted, "New criteria must wait for the verdict")
                gate.countDown()
                assertEquals(1, saving.await().changedVerdicts)
            }
            assertEquals(Verdict.STOP, result(id).verdict)
        }
    }

    /** FR-8 from the other side: an analysis ends during the saving. The very first criteria have no row to lock. */
    @Test
    fun ac8_savingThatIsNotFinishedWhenAnAnalysisEnds() {
        val isComputing = CountDownLatch(1)
        val gate = CountDownLatch(1)
        val slow =
            ProfileStore(TestDatabase.database) { facts, criteria ->
                isComputing.countDown()
                gate.await(5, TimeUnit.SECONDS)
                evaluate(facts, criteria)
            }
        server({ withRate(110.0) }, criteria = null, profiles = slow) {
            result(send(VACANCY))
            coroutineScope {
                val saving = async(Dispatchers.IO) { save(minimum(125.0)) }
                waitFor(isComputing)
                val id = send("$VACANCY 2")
                delay(300.milliseconds)
                assertEquals(VacancyStatus.PROCESSING, read(id).status)
                gate.countDown()
                assertEquals(1, saving.await().changedVerdicts)
                assertEquals(Verdict.STOP, result(id).verdict)
            }
        }
    }

    @Test
    fun ac11_ac33_wrongProfileChangesNothing() =
        server({ fit }, criteria = null) {
            save("""{"criteria":$ALL_CRITERIA,"cv":"CV"}""")
            val before = profile()

            fun with(old: String, new: String) =
                """{"criteria":${ALL_CRITERIA.also { assertTrue(old in it) }.replace(old, new)}}"""
            val bodies =
                listOf(
                    with("""["remote","remote_with_visits"]""", "[]"),
                    with("""["b2b"]""", "[]"),
                    with("remote_with_visits", "not_stated"),
                    with("b2b", "not_stated"),
                    with("b2b", "b2c"),
                    with("up_to_b1", "a2"),
                    with("40", "0"),
                    with("40", "80.5"),
                    with("110", "-5"),
                    with("110", "0"),
                    with("PLN", "other"),
                    with("PLN", "CHF"),
                    with("max_hours_per_week", "max_hours"),
                    with(""""english":"b2",""", ""),
                    "{}",
                    """{"criteria":null}""",
                    """{"cv":"new","phone":"+48 600 100 200"}""",
                    """{"cv":5}""",
                    "[]",
                    "text",
                )
            for (body in bodies) {
                val response = call(HttpMethod.Put, "/profile", body)
                assertEquals(HttpStatusCode.BadRequest, response.status, body)
                response.assertError(HttpStatusCode.BadRequest, ErrorCode.BAD_REQUEST)
            }
            assertEquals(before, profile())
        }

    /** FR-2. */
    @Test
    fun ac12_absentCriteriaAreNotChecked() =
        server({ Extraction.Done(Facts(), record) }, criteria = null) {
            save("""{"criteria":{"work_modes":["remote"],"contracts":["b2b"],"polish":"none","english":"b2"}}""")
            val vacancy = result(send(VACANCY))
            assertEquals(emptyList(), vacancy.stopFactors)
            assertEquals(listOf(Field.WORK_MODE, Field.REGION, Field.CONTRACT), vacancy.questions)
        }

    @Test
    fun ac14_ac16_contactsAreNeitherSavedNorLogged() {
        val secrets = listOf("600 100 200", "jan.testowy@example.com", "example.com/in/jan", "Prosta 5", "30-001")
        val logs =
            logsOf {
                server({ fit }, criteria = null) {
                    val cv =
                        "Jan, Kraków, ul. Prosta 5, 30-001 Kraków, +48 600 100 200, jan.testowy@example.com, " +
                            "https://example.com/in/jan"
                    val saved = save(Json.encodeToString(ProfileUpdate(cv = Change.To(cv))))
                    assertEquals(ContactKind.entries, saved.removedFromCv)
                    assertEquals("Jan, Kraków,, Kraków,,,", saved.cv)
                    assertNull(saved.criteria)
                    assertEquals(saved.cv, profile().cv)
                    val rows = ask("select string_agg(profile::text, '') from profile").orEmpty()
                    for (secret in secrets) assertFalse(secret in rows, secret)
                    // A broken body must not get into the log either.
                    call(HttpMethod.Put, "/profile", """{"cv":"$cv","x":1}""")
                    call(HttpMethod.Put, "/profile", cv)
                }
            }
        for (secret in secrets) {
            assertFalse(secret in logs, logs)
            assertFalse(secret in TestDatabase.logs, secret)
        }
    }

    @Test
    fun ac17_ac18_ac19_cvAndCriteriaChangeApart() =
        server({ fit }, criteria = null) {
            save("""{"criteria":$ALL_CRITERIA,"cv":"CV"}""")
            val verdict = result(send(VACANCY)).verdict
            for (length in listOf(20_001, 300_000)) {
                call(HttpMethod.Put, "/profile", """{"cv":"${"x".repeat(length)}"}""")
                    .assertError(HttpStatusCode.BadRequest, ErrorCode.TEXT_TOO_LONG)
            }
            assertEquals("CV", save(criteria).cv)
            val before = profile()

            assertEquals(20_000, save("""{"cv":"${"x".repeat(20_000)}"}""").cv?.length)
            for (empty in listOf("null", "\"  \"", "\"+48 600 100 200\"")) {
                save("""{"cv":"CV"}""")
                val saved = save("""{"cv":$empty}""")
                assertEquals(null to before.criteria, saved.cv to saved.criteria)
                assertEquals(0, saved.changedVerdicts)
            }
            assertEquals(
                verdict,
                read(
                    call(HttpMethod.Get, "/applications").bodyAsText().substringAfter("\"id\":\"").substringBefore('"'),
                ).verdict,
            )
        }

    @Test
    fun ac25_ac28_everythingIsDeletedButTheMoneyIsStillSpent() {
        val poor = VacancyStore(TestDatabase.database, DailyLimits(BigDecimal("0.03")))
        val page = LoadedPage(VACANCY, null, "jobs.example.com", 1, 1)
        server({ fit }, { page }, criteria = null, store = poor) {
            save("""{"criteria":$ALL_CRITERIA,"cv":"CV"}""")
            val id = send("https://jobs.example.com/offer/1")
            result(id)
            call(HttpMethod.Patch, "/applications/$id", """{"status":"applied","note":"note"}""")
            post(VACANCY).assertError(HttpStatusCode.TooManyRequests, ErrorCode.LIMIT_REACHED)

            // A new table gets here by itself. It needs a row above, and `on delete cascade` from the account.
            val tables =
                ask(
                    "select string_agg(table_name, ' ' order by table_name) from information_schema.tables " +
                        "where table_schema = 'public' and table_type = 'BASE TABLE' and table_name <> 'flyway_schema_history'",
                )!!.split(" ")
            for (table in tables) assertNotEquals("0", ask("select count(*) from $table"), table)
            repeat(2) { assertEquals(HttpStatusCode.NoContent, call(HttpMethod.Delete, "/profile").status) }
            for (
            table in tables -
                setOf(
                    "llm_runs",
                    "sessions",
                )
            ) {
                assertEquals("0", ask("select count(*) from $table"), table)
            }
            assertEquals("1", ask("select count(*) from llm_runs where vacancy_id is null and account_id is null"))
            // It only knows that the deletion was done here (spec 005, FR-23).
            assertEquals("1", ask("select count(*) from sessions where account_id is null and ends_at is not null"))
            assertEquals("1", ask("select count(*) from sessions"))
            call(HttpMethod.Get, "/profile").assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
            // The same person comes back.
            TestDatabase.signIn(TestDatabase.account, SessionKey(TOKEN))
            call(HttpMethod.Get, "/profile").assertError(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            post(VACANCY).assertError(HttpStatusCode.TooManyRequests, ErrorCode.LIMIT_REACHED)
        }
    }

    @Test
    fun ac29_analysisDuringTheDeletionLeavesOnlyItsPrice() {
        val isLoading = CompletableDeferred<Unit>()
        val isReading = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        server(
            {
                isReading.complete(Unit)
                gate.await()
                fit
            },
            {
                isLoading.complete(Unit)
                gate.await()
                LoadedPage(VACANCY, null, "jobs.example.com", 1, 1)
            },
        ) {
            send(VACANCY)
            send("https://jobs.example.com/offer/2")
            isLoading.await()
            isReading.await()
            call(HttpMethod.Delete, "/profile")
            gate.complete(Unit)
            withTimeout(5.seconds) { while (ask("select count(*) from llm_runs") != "1") delay(10.milliseconds) }
            delay(200.milliseconds)
            assertEquals(
                "0 0 1",
                ask(
                    "select concat_ws(' ', (select count(*) from vacancies), (select count(*) from page_loads), " +
                        "(select count(*) from llm_runs))",
                ),
            )
        }
    }

    /** NFR-1. */
    @Test
    fun ac32_fiveHundredVerdictsInTwoSeconds() =
        server({ withRate(110.0) }, criteria = minimum(100.0)) {
            result(send(VACANCY))
            execute(
                """
                with copies as (
                    insert into vacancies (account_id, text, status, analyzed_at)
                    select '${TestDatabase.account}', 'text', 'done', now() from generate_series(1, 499) returning id
                )
                insert into facts (vacancy_id, llm_run_id, facts) select c.id, f.llm_run_id, f.facts from copies c, facts f
                """,
            )
            save(minimum(100.0))
            val time = measureTime { assertEquals(500, save(minimum(125.0)).changedVerdicts) }
            assertTrue(time < 2.seconds, "$time")
        }

    private fun minimum(amount: Double) = criteria.copy(minRate = MinRate(amount, Currency.PLN, Period.HOUR))

    private fun withRate(max: Double) =
        fit.copy(
            facts =
                fit.facts.copy(
                    rate = RateFact(RateAnswer.STATED, 90.0, max, Currency.PLN, Period.HOUR, "PLN per hour"),
                ),
        )

    private suspend fun ApplicationTestBuilder.put(criteria: Criteria): HttpResponse =
        call(HttpMethod.Put, "/profile", Json.encodeToString(ProfileUpdate(criteria)))

    private suspend fun ApplicationTestBuilder.save(criteria: Criteria): Profile = put(criteria).profile()

    private suspend fun ApplicationTestBuilder.save(body: String): Profile =
        call(HttpMethod.Put, "/profile", body).profile()

    private suspend fun ApplicationTestBuilder.profile(): Profile = call(HttpMethod.Get, "/profile").profile()

    private suspend fun HttpResponse.profile(): Profile {
        assertEquals(HttpStatusCode.OK, status, bodyAsText())
        return Json.decodeFromString(bodyAsText())
    }

    /** Does not block the threads of the server. */
    private suspend fun waitFor(latch: CountDownLatch) =
        withTimeout(5.seconds) { while (latch.count > 0) delay(10.milliseconds) }

    private suspend fun execute(sql: String) {
        TestDatabase.database.transaction { connection -> connection.createStatement().use { it.execute(sql) } }
    }

    private companion object {
        const val ALL_CRITERIA =
            """{"work_modes":["remote","remote_with_visits"],"contracts":["b2b"],"polish":"up_to_b1",""" +
                """"english":"b2",""" +
                """"max_hours_per_week":40,"min_rate":{"amount":110,"currency":"PLN","period":"hour"},""" +
                """"needs_parallel_work":true}"""

        /** jsonb cannot keep the zero character, so the database refuses this row. */
        val BROKEN = listOf(StopFactor(Field.RATE, listOf("\u0000")))
    }
}

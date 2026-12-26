package com.jobhunter2.server

import com.jobhunter2.analysis.ChoiceFact
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.ApiError
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyId
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancyText
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.LlmClient
import com.jobhunter2.extraction.LlmPrice
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.LlmReply
import com.jobhunter2.extraction.LlmRequest
import com.jobhunter2.extraction.Matching
import com.jobhunter2.extraction.TokenUsage
import com.jobhunter2.pages.LoadedPage
import com.jobhunter2.server.db.AccountStore
import com.jobhunter2.server.db.ApplicationStore
import com.jobhunter2.server.db.DailyLimits
import com.jobhunter2.server.db.MatchStore
import com.jobhunter2.server.db.ProfileStore
import com.jobhunter2.server.db.SessionKey
import com.jobhunter2.server.db.TestDatabase
import com.jobhunter2.server.db.VacancyStore
import com.jobhunter2.server.db.update
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.BeforeTest
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The server with a real database. Only the LLM and the pages are not real. */
abstract class VacancyApiCase {
    protected val store = VacancyStore(TestDatabase.database, NO_LIMIT)
    protected val accounts = AccountStore(TestDatabase.database)
    protected val google = FakeGoogle(accounts)
    protected val criteria =
        Criteria(
            setOf(WorkMode.REMOTE),
            setOf(ContractType.B2B),
            LanguageSkill.UP_TO_B1,
            LanguageSkill.C1_PLUS,
            needsParallelWork = true,
        )
    protected val record = LlmRecord("model-1", "facts-1", 1, 5_000, 700, 0.017, 4_100)
    protected val fit = Extraction.Done(Facts(workMode = ChoiceFact(WorkMode.REMOTE, "Work is fully remote")), record)
    protected val stop = Extraction.Done(Facts(workMode = ChoiceFact(WorkMode.OFFICE, "office")), record)

    /** Every text that went to the extraction. */
    protected val texts = ConcurrentLinkedQueue<String>()

    /** Every vacancy and CV that went to the comparison. */
    protected val matched = ConcurrentLinkedQueue<Pair<String, String>>()

    /** Every link that went to the loader. */
    protected val links = ConcurrentLinkedQueue<String>()

    /** Tests that do not wait for the end of an analysis leave it unfinished. A restart in another test would take it. */
    @BeforeTest
    fun forgetUnfinishedAnalyses() =
        runBlocking {
            TestDatabase.database.transaction { it.update("delete from vacancies where status = 'processing'") }
            Unit
        }

    protected fun server(
        extract: suspend (String) -> Extraction,
        loadPage: suspend (String) -> LoadedPage = { error("This test has no pages") },
        restart: Boolean = false,
        criteria: Criteria? = this.criteria,
        store: VacancyStore = this.store,
        profiles: ProfileStore = ProfileStore(TestDatabase.database),
        matches: MatchStore = MatchStore(TestDatabase.database, NO_LIMIT),
        cv: String? = null,
        match: suspend (String, String) -> Matching = { _, _ -> error("This test has no CV") },
        signIn: SignIn = google.signIn(),
        test: suspend ApplicationTestBuilder.() -> Unit,
    ) = MatchRunner(matches) { text, usedCv ->
        matched += text to usedCv
        match(text, usedCv)
    }.use { matchRunner ->
        AnalysisRunner(
            store,
            loadPage = {
                links += it
                loadPage(it)
            },
            extract = {
                texts += it
                extract(it)
            },
            startMatch = matchRunner::start,
        ).use { runner ->
            runBlocking {
                TestDatabase.setProfile(criteria, cv)
                TestDatabase.signIn(TestDatabase.account, SessionKey(TOKEN))
            }
            testApplication {
                application {
                    val services =
                        Services(
                            signIn,
                            accounts,
                            store,
                            runner,
                            matches,
                            matchRunner,
                            ApplicationStore(TestDatabase.database),
                            profiles,
                        )
                    jobHunter(services, isReady = { true })
                }
                if (restart) {
                    store.recalculate()
                    runner.resume()
                    matchRunner.resume()
                }
                test()
            }
        }
    }

    protected suspend fun ApplicationTestBuilder.post(text: String, key: String? = null): HttpResponse =
        client.post("/vacancies") {
            bearerAuth(TOKEN)
            contentType(ContentType.Application.Json)
            key?.let { header(IDEMPOTENCY_KEY, it) }
            setBody(Json.encodeToString(VacancyText(text)))
        }

    protected suspend fun ApplicationTestBuilder.put(id: String, text: String): HttpResponse =
        client.put("/vacancies/$id/text") {
            bearerAuth(TOKEN)
            contentType(ContentType.Application.Json)
            setBody(Json.encodeToString(VacancyText(text)))
        }

    /** [body] is JSON by hand: the app of tomorrow can send what our types cannot. */
    protected suspend fun ApplicationTestBuilder.call(
        method: HttpMethod,
        path: String,
        body: String? = null,
        session: String? = TOKEN,
    ): HttpResponse =
        client.request(path) {
            this.method = method
            session?.let(::bearerAuth)
            if (body != null) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }

    protected suspend fun ApplicationTestBuilder.send(text: String, key: String? = null): String {
        val response = post(text, key)
        assertEquals(HttpStatusCode.Accepted, response.status)
        return Json.decodeFromString<VacancyId>(response.bodyAsText()).id
    }

    protected suspend fun ApplicationTestBuilder.get(id: String): HttpResponse =
        client.get("/vacancies/$id") { bearerAuth(TOKEN) }

    protected suspend fun ApplicationTestBuilder.read(id: String): Vacancy = Json.decodeFromString(get(id).bodyAsText())

    protected suspend fun ApplicationTestBuilder.fieldsOf(id: String): Set<String> =
        Json.parseToJsonElement(get(id).bodyAsText()).jsonObject.keys

    /** Asks until the analysis ends, as the app does. */
    protected suspend fun ApplicationTestBuilder.result(id: String): Vacancy =
        withTimeout(5.seconds) {
            var vacancy = read(id)
            while (vacancy.status == VacancyStatus.PROCESSING) {
                delay(10.milliseconds)
                vacancy = read(id)
            }
            vacancy
        }

    protected suspend fun HttpResponse.assertError(expected: HttpStatusCode, code: ErrorCode) {
        assertEquals(expected to code, status to Json.decodeFromString<ApiError>(bodyAsText()).code)
    }

    protected suspend fun signInSecond() = TestDatabase.signIn(TestDatabase.stranger, SessionKey(SECOND))

    /** The next UTC day: then the limit opens again (spec 005, FR-26). */
    protected fun nextDay(): Instant =
        Instant.fromEpochSeconds((Clock.System.now().epochSeconds / DAY_SECONDS + 1) * DAY_SECONDS)

    protected suspend fun journalOf(id: String): Int =
        ask("select count(*) from llm_runs where vacancy_id = '$id'")!!.toInt()

    protected suspend fun ask(sql: String): String? =
        TestDatabase.database.transaction { connection ->
            connection.createStatement().executeQuery(sql).use {
                it.next()
                it.getString(1)
            }
        }

    protected class FakeLlm(
        private val answer: String,
    ) : LlmClient {
        override val model = "fake-1"
        override val price = LlmPrice(input = 2.0, output = 10.0)

        override suspend fun ask(request: LlmRequest) = LlmReply.Answer(answer, TokenUsage(1_000, 100))
    }

    protected companion object {
        /** The session of [TestDatabase.account]. */
        const val TOKEN = "0123456789abcdef0123456789abcdef"

        private const val DAY_SECONDS = 86_400L

        /** The session of the second person, see [signInSecond]. */
        const val SECOND = "fedcba9876543210fedcba9876543210"

        /** All tests share one database, so together they spend more than one day allows. */
        val NO_LIMIT = DailyLimits(BigDecimal("1000000"))

        /** What the LLM returns for [VACANCY]. */
        val ANSWER =
            """
            {"kind":"vacancy","title":"Senior Android Developer","company":"Bikes Unlimited","facts":{
              "work_mode":{"quote":"in the office 2 days a week","value":"hybrid"},
              "region":{"quote":"","value":"not_stated"},
              "contract":{"quote":"B2B contract","value":["b2b"]},
              "polish":{"quote":"","value":"not_stated"},
              "english":{"quote":"Good English is required","value":"required_no_level"},
              "workload":{"quote":"","value":"not_stated","hours_min":null,"hours_max":null},
              "rate":{"quote":"","value":"not_stated","min":null,"max":null,"currency":null,"period":null},
              "exclusivity":{"quote":"","value":"not_stated"}}}
            """

        val VACANCY =
            """
            Senior Android Developer

            We build an app for bike rental. You will own the Android client and work with a team of five.
            We meet in the office 2 days a week. We offer a B2B contract, 150-180 PLN per hour.
            Good English is required.
            """.trimIndent()
    }
}

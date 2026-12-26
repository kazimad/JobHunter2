package com.jobhunter2.server

import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.VacancyId
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancyText
import com.jobhunter2.extraction.Matching
import com.jobhunter2.pages.LoadedPage
import com.jobhunter2.server.db.SessionKey
import com.jobhunter2.server.db.TestDatabase
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Nobody sees or changes the data of somebody else (`docs/specs/005-sign-in-and-limits.md`, FR-19…FR-23).
 * The first person has the session [TOKEN], the second one [SECOND].
 */
class TwoPeopleTest : VacancyApiCase() {
    private val match = Matching.Done(emptyList(), record)
    private val page = LoadedPage(VACANCY, null, "jobs.example.com", 1, 1)

    @BeforeTest
    fun clean() =
        runBlocking {
            TestDatabase.clean()
            TestDatabase.setProfile(criteria, cv = "Second CV", account = TestDatabase.stranger)
            TestDatabase.signIn(TestDatabase.stranger, SessionKey(SECOND))
        }

    @Test
    fun ac22_somebodyElsesVacancyIsLikeNoVacancy() =
        twoPeople {
            val mine = done(send(VACANCY))
            call(HttpMethod.Patch, "/applications/$mine", """{"status":"applied","note":"mine"}""")
            val before = everythingOf(TestDatabase.account)

            val requests =
                listOf<Triple<HttpMethod, String, String?>>(
                    Triple(HttpMethod.Get, "/vacancies/ID", null),
                    Triple(
                        HttpMethod.Put,
                        "/vacancies/ID/text",
                        Json.encodeToString(VacancyText("$VACANCY And more.")),
                    ),
                    Triple(HttpMethod.Post, "/vacancies/ID/cv-match", null),
                    Triple(HttpMethod.Patch, "/applications/ID", """{"status":"rejected"}"""),
                    Triple(HttpMethod.Delete, "/vacancies/ID", null),
                )
            for ((method, path, body) in requests) {
                val expected = if (method == HttpMethod.Delete) HttpStatusCode.NoContent else HttpStatusCode.NotFound
                val answers =
                    listOf(mine, UUID.randomUUID().toString()).map { id ->
                        val response = call(method, path.replace("ID", id), body, SECOND)
                        assertEquals(expected, response.status, "$method $path")
                        response.bodyAsText().substringBefore("request_id")
                    }
                assertEquals(answers[0], answers[1], "$method $path")
            }
            val list = call(HttpMethod.Get, "/applications", session = SECOND)
            assertEquals("""{"applications":[]}""", list.bodyAsText())
            assertEquals(before, everythingOf(TestDatabase.account))
            assertEquals(1, texts.size)
        }

    @Test
    fun ac23_oneLinkAndOneKeyAreTwoVacancies() =
        twoPeople {
            val key = UUID.randomUUID().toString()
            val link = "https://jobs.example.com/offer/1"
            val byLink = listOf(TOKEN, SECOND).map { done(sendAs(it, link, key), it) }
            assertNotEquals(byLink[0], byLink[1])
            // The second person must not see by the speed that somebody has this vacancy.
            assertEquals(2 to 2, links.size to texts.size)

            val textKey = UUID.randomUUID().toString()
            val byText = listOf(TOKEN, SECOND).map { done(sendAs(it, VACANCY, textKey), it) }
            assertNotEquals(byText[0], byText[1])
            assertEquals(byText, listOf(TOKEN, SECOND).map { sendAs(it, VACANCY, textKey) })
            assertEquals(byLink, listOf(TOKEN, SECOND).map { sendAs(it, link, null, HttpStatusCode.OK) })
            assertEquals(4, texts.size)
        }

    @Test
    fun ac24_newCriteriaAndCvAreOnlyOnesOwn() =
        twoPeople {
            val mine = done(send(VACANCY))
            val other = done(sendAs(SECOND, VACANCY), SECOND)
            val before = everythingOf(TestDatabase.stranger)
            val body =
                """{"cv":"New CV","criteria":{"work_modes":["office"],"contracts":["b2b"],"polish":"none","english":"b2"}}"""
            val answer = call(HttpMethod.Put, "/profile", body)
            assertContains(answer.bodyAsText(), "\"changed_verdicts\":1")
            assertEquals(Verdict.STOP, read(mine).verdict)
            assertEquals(true, read(mine).cvMatch?.outdated)
            assertEquals(before, everythingOf(TestDatabase.stranger))
            assertContains(call(HttpMethod.Get, "/profile", session = SECOND).bodyAsText(), "Second CV")

            // Without a CV there are no comparisons, but only for one person.
            call(HttpMethod.Put, "/profile", """{"cv":null}""")
            assertEquals("1", ask("select count(*) from cv_matches where vacancy_id = '$other'"))
            assertEquals("0", ask("select count(*) from cv_matches where vacancy_id = '$mine'"))
            assertEquals(listOf("CV", "Second CV"), matched.map { it.second }.sorted())
        }

    @Test
    fun ac25_deletionLeavesTheOtherPerson() =
        twoPeople {
            done(send("https://jobs.example.com/offer/1"))
            done(sendAs(SECOND, "https://jobs.example.com/offer/1"), SECOND)
            val before = everythingOf(TestDatabase.stranger)

            assertEquals(HttpStatusCode.NoContent, call(HttpMethod.Delete, "/profile").status)
            assertEquals("", everythingOf(TestDatabase.account))
            assertEquals("0", ask("select count(*) from sessions where account_id = '${TestDatabase.account}'"))
            assertEquals(before, everythingOf(TestDatabase.stranger))
            assertEquals(HttpStatusCode.OK, call(HttpMethod.Get, "/profile", session = SECOND).status)
            // The prices of both people stay: two analyses and two comparisons.
            assertEquals("4", ask("select count(*) from llm_runs"))
            assertEquals("2", ask("select count(*) from llm_runs where account_id is null and vacancy_id is null"))

            // The same person comes back and finds nothing.
            val again = accounts.signIn("google-${TestDatabase.account}")
            assertNotEquals(TestDatabase.account, again.account)
            val list = call(HttpMethod.Get, "/applications", session = again.key.value)
            assertEquals("""{"applications":[]}""", list.bodyAsText())
        }

    /** Every person has their own criteria, and new rules reach both. */
    @Test
    fun restartFindsTheWorkOfBoth() {
        twoPeople {
            done(send(VACANCY))
            done(sendAs(SECOND, VACANCY), SECOND)
        }
        runBlocking {
            TestDatabase.database.transaction { connection ->
                connection.createStatement().use { it.executeUpdate("update verdicts set verdict = 'stop'") }
            }
            assertEquals(2, store.recalculate())
            assertEquals("2", ask("select count(*) from verdicts where verdict = 'fit'"))
        }
    }

    private fun twoPeople(test: suspend ApplicationTestBuilder.() -> Unit) =
        server({ fit }, { page }, cv = "CV", match = { _, _ -> match }, test = test)

    private suspend fun ApplicationTestBuilder.sendAs(
        session: String,
        text: String,
        key: String? = null,
        expected: HttpStatusCode = HttpStatusCode.Accepted,
    ): String {
        val response: HttpResponse =
            client.post("/vacancies") {
                bearerAuth(session)
                contentType(ContentType.Application.Json)
                key?.let { header(IDEMPOTENCY_KEY, it) }
                setBody(Json.encodeToString(VacancyText(text)))
            }
        assertEquals(expected, response.status)
        return Json.decodeFromString<VacancyId>(response.bodyAsText()).id
    }

    /** Waits for the analysis and the comparison. */
    private suspend fun ApplicationTestBuilder.done(id: String, session: String = TOKEN): String {
        withTimeout(5.seconds) {
            while (true) {
                val vacancy = call(HttpMethod.Get, "/vacancies/$id", session = session).bodyAsText()
                if (VacancyStatus.PROCESSING.name.lowercase() !in vacancy && "\"cv_match\"" in vacancy) break
                delay(10.milliseconds)
            }
        }
        return id
    }

    /** All rows that belong to this person. */
    private suspend fun everythingOf(account: UUID): String {
        val mine = "vacancy_id in (select id from vacancies where account_id = '$account')"
        val parts =
            listOf(
                "select string_agg(t::text, '' order by id) from vacancies t where account_id = '$account'",
                "select string_agg(t::text, '' order by vacancy_id) from facts t where $mine",
                "select string_agg(t::text, '' order by vacancy_id) from verdicts t where $mine",
                "select string_agg(t::text, '' order by vacancy_id) from cv_matches t where $mine",
                "select string_agg(t::text, '' order by id) from status_changes t where $mine",
                "select string_agg(t::text, '') from profile t where account_id = '$account'",
                "select string_agg(t::text, '' order by id) from llm_runs t where account_id = '$account'",
                "select string_agg(t::text, '' order by id) from page_loads t where account_id = '$account'",
            )
        return ask("select concat_ws('|', ${parts.joinToString { "($it)" }})").orEmpty()
    }

    private companion object {
        const val SECOND = "fedcba9876543210fedcba9876543210"
    }
}

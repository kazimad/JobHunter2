package com.jobhunter2.server

import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.Applications
import com.jobhunter2.api.Change
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.PageProblem
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.pages.LoadedPage
import com.jobhunter2.server.db.TestDatabase
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Test names start with the acceptance criterion from `docs/specs/003-analysis-and-applications.md`. */
class ApplicationApiTest : VacancyApiCase() {
    @Test
    fun ac15_newVacancyIsAnApplicationToDecide() =
        server({ fit.copy(title = "Senior Android Developer", company = "Bikes Unlimited") }) {
            val first = send(VACANCY)
            val second = send(VACANCY)
            val vacancy = result(second)
            result(first)

            val all = list()
            assertTrue(all.indexOfFirst { it.id == second } < all.indexOfFirst { it.id == first })
            val row = all.first { it.id == second }
            assertEquals(ApplicationStatus.DECIDING, row.application.status)
            assertEquals(row.vacancy.createdAt, row.application.statusChangedAt)
            assertEquals(vacancy.application, row.application)
            assertEquals(
                listOf(
                    VacancyStatus.DONE,
                    Verdict.FIT,
                    "Senior Android Developer",
                    "Bikes Unlimited",
                    vacancy.analyzedAt,
                ),
                with(row.vacancy) { listOf(status, verdict, title, company, analyzedAt) },
            )
            assertFalse("rental" in call(HttpMethod.Get, "/applications").bodyAsText(), "The list has no texts")
        }

    @Test
    fun s2_vacancyWithoutAResultIsInTheListToo() {
        val gate = CompletableDeferred<Unit>()
        server({
            gate.await()
            Extraction.NotAVacancy(record)
        }) {
            val id = send(VACANCY)
            assertEquals(VacancyStatus.PROCESSING, row(id).vacancy.status)
            gate.complete(Unit)
            result(id)
            assertEquals(VacancyStatus.NOT_A_VACANCY to null, row(id).vacancy.let { it.status to it.verdict })
        }
    }

    @Test
    fun ac51_rowSaysWhatIsWrong() {
        server({ stop }, { LoadedPage(null, PageProblem.BLOCKED, "jobs.example.com", 0, 80) }) {
            val stopped = send(VACANCY)
            result(stopped)
            val facts = read(stopped).stopFactors!!
            assertTrue(facts.isNotEmpty())
            assertEquals(Verdict.STOP to facts.size, row(stopped).vacancy.let { it.verdict to it.stopCount })

            val refused = send("https://jobs.example.com/offer/${UUID.randomUUID()}")
            result(refused)
            assertEquals(PageProblem.BLOCKED to 0, row(refused).vacancy.let { it.reason to it.stopCount })
        }
    }

    @Test
    fun ac16_ac21_absentFieldsStay() =
        server({ stop }) {
            val id = send(VACANCY)
            val applied = change(id, """{"status":"applied","next_step_on":"2027-01-01","note":"Ask about the team"}""")
            assertEquals(ApplicationStatus.APPLIED, applied.status)
            assertEquals(LocalDate(2027, 1, 1) to "Ask about the team", applied.nextStepOn to applied.note)

            val noted = change(id, """{"note":"Zażółć 🚲"}""")
            assertEquals(applied.copy(note = "Zażółć 🚲"), noted)
            assertEquals(noted, change(id, "{}"))
            assertEquals(noted.copy(nextStepOn = null), change(id, """{"next_step_on":null}"""))
            assertEquals(noted.copy(nextStepOn = null, note = null), change(id, """{"note":null}"""))
            assertEquals(read(id).application, row(id).application)
        }

    @Test
    fun ac17_ac34_everyChangeOfTheStatusIsAnEvent() =
        server({ fit }) {
            val id = send(VACANCY)
            age(id, 2.days)
            val skipped = Clock.System.now() - 5.hours
            val returned = skipped + 3.seconds
            change(id, """{"status":"skipped","changed_at":"$skipped"}""")
            val last = change(id, """{"status":"deciding","changed_at":"$returned"}""")
            assertEquals(returned.toEpochMilliseconds(), last.statusChangedAt.toEpochMilliseconds())
            assertEquals(
                listOf("deciding skipped" to skipped, "skipped deciding" to returned).map { (text, time) ->
                    text to time.toEpochMilliseconds()
                },
                events(id),
            )
        }

    @Test
    fun ac19_ac47_nextStageDropsTheOldDate() =
        server({ fit }) {
            val id = send(VACANCY)
            for (stage in listOf("interview", "offer")) {
                assertNotNull(change(id, """{"status":"applied","next_step_on":"2027-01-01"}""").nextStepOn)
                assertNull(change(id, """{"status":"$stage"}""").nextStepOn)
                assertNotNull(change(id, """{"next_step_on":"2027-02-01"}""").nextStepOn)
                // The same status again is not a new stage.
                assertNotNull(change(id, """{"status":"$stage"}""").nextStepOn)
                change(id, """{"status":"applied"}""")
                val moved = change(id, """{"status":"$stage","next_step_on":"2027-03-01"}""")
                assertEquals(LocalDate(2027, 3, 1), moved.nextStepOn)
            }
        }

    @Test
    fun ac20_ac41_finalStatusHasNoDateButIsNotForever() =
        server({ fit }) {
            val id = send(VACANCY)
            for (end in listOf("rejected", "skipped")) {
                change(id, """{"status":"applied","next_step_on":"2027-01-01"}""")
                assertNull(change(id, """{"status":"$end"}""").nextStepOn)
                assertNull(change(id, """{"next_step_on":"2027-01-01"}""").nextStepOn)
                change(id, """{"status":"applied"}""")
                val answer =
                    call(HttpMethod.Patch, "/applications/$id", """{"status":"$end","next_step_on":"2027-01-01"}""")
                assertEquals(HttpStatusCode.OK, answer.status)
                assertFalse("next_step_on" in answer.bodyAsText())
                assertEquals(ApplicationStatus.INTERVIEW, change(id, """{"status":"interview"}""").status)
            }
        }

    @Test
    fun ac22_ac42_wrongChangeIsRefusedAsAWhole() {
        val logs =
            logsOf {
                server({ fit }) {
                    val id = send(VACANCY)
                    val before = change(id, """{"status":"applied","next_step_on":"2027-01-01","note":"old"}""")
                    val bodies =
                        listOf(
                            """{"status":"hired","note":"new"}""",
                            """{"status":"offer","next_step_on":"tomorrow"}""",
                            """{"status":"offer","next_step_on":"2027-02-30"}""",
                            """{"status":"offer","next_step_on":"+20270-01-01"}""",
                            """{"status":"offer","changed_at":"now"}""",
                            """{"status":"offer","note":"${"secret-note".padEnd(2_001, '.')}"}""",
                            """["offer"]""",
                            "secret-note",
                        )
                    for (body in bodies) {
                        patch(id, body).assertError(HttpStatusCode.BadRequest, ErrorCode.BAD_REQUEST)
                    }
                    patch(id, """{"status":"offer","note":"${"secret-note".padEnd(300_000, '.')}"}""")
                        .assertError(HttpStatusCode.BadRequest, ErrorCode.TEXT_TOO_LONG)
                    assertEquals(before, read(id).application)
                    assertEquals(2_000, change(id, """{"note":"${"secret-note".padEnd(2_000, '.')}"}""").note?.length)
                    assertEquals(1, events(id).size)
                }
            }
        assertFalse("secret-note" in logs, logs)
        assertFalse("secret-note" in TestDatabase.logs)
    }

    @Test
    fun unknownApplicationIsNotFound() =
        server({ fit }) {
            for (id in listOf(UUID.randomUUID().toString(), "not-an-id")) {
                patch(id, "{}").assertError(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            }
        }

    @Test
    fun ac35_ac36_clockOfThePhoneAndRepeatedRequests() =
        server({ fit }) {
            val id = send(VACANCY)
            val created = row(id).vacancy.createdAt
            val before = Clock.System.now()
            val body = """{"status":"applied","changed_at":"${before + 1.hours}"}"""
            val applied = change(id, body)
            // The clocks of the database in Docker and of this computer can differ a little.
            assertTrue(applied.statusChangedAt < before + 30.seconds, "${applied.statusChangedAt}")
            assertEquals(applied, change(id, body))
            assertEquals(1, events(id).size)

            assertEquals(
                created,
                change(id, """{"status":"offer","changed_at":"2020-01-01T00:00:00Z"}""").statusChangedAt,
            )
            assertEquals(
                created,
                change(id, """{"status":"applied","changed_at":"-999999-01-01T00:00:00Z"}""").statusChangedAt,
            )
            change(id, """{"status":"offer","changed_at":"+999999-01-01T00:00:00Z"}""")
        }

    @Test
    fun ac23_ac25_deletedApplicationLeavesOnlyThePrice() =
        server({ fit.copy(record = record.copy(model = "ac23")) }) {
            val id = send(VACANCY)
            result(id)
            change(id, """{"status":"applied","note":"note"}""")
            repeat(2) { assertEquals(HttpStatusCode.NoContent, call(HttpMethod.Delete, "/vacancies/$id").status) }

            get(id).assertError(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            assertFalse(list().any { it.id == id })
            for (table in listOf("facts", "verdicts", "status_changes", "llm_runs")) {
                assertEquals("0", ask("select count(*) from $table where vacancy_id = '$id'"), table)
            }
            assertEquals("0.017000", ask("select cost_usd from llm_runs where model = 'ac23'"))
        }

    @Test
    fun ac24_vacancyDeletedDuringItsAnalysisDoesNotComeBack() {
        val gate = CompletableDeferred<Unit>()
        val running = CompletableDeferred<Unit>()
        server({
            running.complete(Unit)
            gate.await()
            fit.copy(record = record.copy(model = "ac24"))
        }) {
            val id = send(VACANCY)
            running.await()
            call(HttpMethod.Delete, "/vacancies/$id")
            gate.complete(Unit)
            withTimeout(5.seconds) {
                while (ask("select count(*) from llm_runs where model = 'ac24' and vacancy_id is null") != "1") {
                    delay(10.milliseconds)
                }
            }
            get(id).assertError(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
        }
    }

    @Test
    fun ac16_s3_sameLinkAfterTheDeletionIsANewVacancy() =
        server({ fit }, { LoadedPage(VACANCY, null, "jobs.example.com", 1, 1) }) {
            val link = "https://jobs.example.com/offer/${UUID.randomUUID()}"
            val id = send(link)
            result(id)
            call(HttpMethod.Delete, "/vacancies/$id")
            val again = send(link)
            assertNotEquals(id, again)
            assertEquals(Verdict.FIT, result(again).verdict)
        }

    /** What the app writes, the server understands: null and an absent field are different. */
    @Test
    fun patchKeepsTheDifferenceBetweenNullAndNothing() {
        val patches =
            mapOf(
                ApplicationPatch() to "{}",
                ApplicationPatch(nextStepOn = Change.To(null)) to """{"next_step_on":null}""",
                ApplicationPatch(
                    ApplicationStatus.OFFER,
                    Change.To(LocalDate(2027, 1, 1)),
                    Change.To("n"),
                    Instant.parse("2026-12-25T09:12:40Z"),
                ) to """{"status":"offer","next_step_on":"2027-01-01","note":"n",""" +
                    """"changed_at":"2026-12-25T09:12:40Z"}""",
            )
        val formats =
            listOf(
                Json,
                Json {
                    explicitNulls = false
                    coerceInputValues = true
                },
            )
        for (json in formats) {
            for ((patch, body) in patches) {
                assertEquals(body, json.encodeToString(patch))
                assertEquals(patch, json.decodeFromString(body))
            }
        }
    }

    private suspend fun ApplicationTestBuilder.list(): List<ApplicationSummary> =
        Json.decodeFromString<Applications>(call(HttpMethod.Get, "/applications").bodyAsText()).applications

    private suspend fun ApplicationTestBuilder.row(id: String) = list().single { it.id == id }

    private suspend fun ApplicationTestBuilder.patch(id: String, body: String): HttpResponse =
        call(HttpMethod.Patch, "/applications/$id", body)

    private suspend fun ApplicationTestBuilder.change(id: String, body: String): Application {
        val response = patch(id, body)
        assertEquals(HttpStatusCode.OK, response.status, body)
        return Json.decodeFromString(response.bodyAsText())
    }

    /** The vacancy was created [time] ago. */
    private suspend fun age(id: String, time: Duration) {
        TestDatabase.database.transaction { connection ->
            connection.createStatement().use {
                it.executeUpdate(
                    "update vacancies set created_at = created_at - interval '${time.inWholeSeconds} s' where id = '$id'",
                )
            }
        }
    }

    private suspend fun events(id: String): List<Pair<String, Long>> =
        TestDatabase.database.transaction { connection ->
            connection
                .createStatement()
                .executeQuery(
                    "select old_status || ' ' || new_status, floor(extract(epoch from changed_at) * 1000) " +
                        "from status_changes where vacancy_id = '$id' order by id",
                ).use { rows -> buildList { while (rows.next()) add(rows.getString(1) to rows.getLong(2)) } }
        }
}

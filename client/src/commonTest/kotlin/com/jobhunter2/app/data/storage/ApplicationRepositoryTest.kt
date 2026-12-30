package com.jobhunter2.app.data.storage

import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.Change
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.ACCOUNT
import com.jobhunter2.app.FakeApplicationDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.FakeSessionStore
import com.jobhunter2.app.SESSION
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult
import com.jobhunter2.app.json
import com.jobhunter2.app.list
import com.jobhunter2.app.repository
import com.jobhunter2.app.row
import com.jobhunter2.app.time
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Spec 003, FR-25 and FR-26. */
@OptIn(ExperimentalCoroutinesApi::class)
class ApplicationRepositoryTest {
    private val dao = FakeApplicationDao()
    private val sessions = FakeSessionStore()
    private var scheduled = 0
    private val offline: Answer = { throw IOException("no network") }
    private val applied = ApplicationPatch(ApplicationStatus.APPLIED, changedAt = time("2026-12-25T10:00:00Z"))
    private val interview = ApplicationPatch(ApplicationStatus.INTERVIEW, changedAt = time("2026-12-25T11:00:00Z"))

    @Test
    fun `ac33 without a network the list and the opened analyses are there`() =
        test { server, applications ->
            assertNull(applications.refreshedAt.first())
            server.answer = { json(list(row("v1"), row("v2"))) }
            assertNull(applications.refresh())
            server.answer = { json(DONE) }
            applications.load("v1")
            server.answer = offline
            assertEquals(ApiFailure.ServerSilent, applications.refresh())
            assertEquals(setOf("v1", "v2"), dao.rows.value.keys)
            assertNotNull(applications.refreshedAt.first())
            val opened = applications.watch("v1").first()
            assertEquals(Verdict.STOP to 1, opened?.vacancy?.verdict to opened?.summary?.vacancy?.stopCount)
            assertNull(applications.watch("v2").first()?.vacancy)
        }

    @Test
    fun `what the server does not have any more leaves the phone`() =
        test { server, applications ->
            server.answer = { json(list(row("v1"))) }
            applications.refresh()
            server.answer = { json(DONE) }
            applications.load("v1")
            server.answer = { json(list(row("v2"))) }
            applications.refresh()
            assertEquals(setOf("v2"), dao.rows.value.keys)
            assertEquals(emptyMap(), dao.analyses.value)
        }

    @Test
    fun `ac34 two changes without a network come to the server in their order`() =
        test { server, applications ->
            server.answer = { json(list(row("v1"))) }
            applications.refresh()
            server.answer = offline
            applications.change("v1", applied)
            applications.change("v1", interview)
            assertEquals(ApplicationStatus.INTERVIEW, status("v1"))
            assertEquals(2, scheduled)
            // The server still has the old status, and the user must not see it.
            server.answer = { json(list(row("v1"))) }
            applications.refresh()
            assertEquals(ApplicationStatus.INTERVIEW, status("v1"))
            assertEquals(
                interview.changedAt,
                dao.rows.value["v1"]
                    ?.summary
                    ?.application
                    ?.statusChangedAt,
            )

            server.requests.clear()
            server.answer = echo
            assertNull(applications.push())
            assertEquals(listOf(applied, interview), server.requests.map { it.patch })
            assertEquals(ApplicationStatus.INTERVIEW, status("v1"))
            assertEquals(emptyList(), dao.changes.value)
        }

    @Test
    fun `a change with a lost answer is sent again word for word`() =
        test { server, applications ->
            server.answer = offline
            applications.change("v1", applied)
            applications.push()
            server.answer = echo
            applications.push()
            assertEquals(3, server.requests.size)
            assertEquals(setOf(applied), server.requests.map { it.patch }.toSet())
        }

    @Test
    fun `ac54 a refused change does not stop the others`() =
        test { server, applications ->
            server.answer = { json(list(row("v1"))) }
            applications.refresh()
            server.answer = offline
            val note = ApplicationPatch(note = Change.To("Ask about the team"))
            val date = ApplicationPatch(nextStepOn = Change.To(LocalDate(2027, 1, 8)))
            listOf(applied, note, date).forEach { applications.change("v1", it) }
            assertEquals(
                "Ask about the team",
                dao.rows.value["v1"]
                    ?.summary
                    ?.application
                    ?.note,
            )

            var onServer = row("v1").application
            server.requests.clear()
            server.answer = {
                when {
                    it.method == HttpMethod.Get -> json(list(row("v1").copy(application = onServer)))
                    it.patch == note -> json("""{"code":"bad_request"}""", HttpStatusCode.BadRequest)
                    else -> {
                        onServer = onServer.changed(it.patch)
                        json(Json.encodeToString(onServer))
                    }
                }
            }
            assertNull(applications.push())
            assertEquals(
                listOf(applied, note, date),
                server.requests.filter { it.method == HttpMethod.Patch }.map { it.patch },
            )
            assertEquals(
                onServer,
                dao.rows.value["v1"]
                    ?.summary
                    ?.application,
            )
            assertEquals(null to LocalDate(2027, 1, 8), onServer.note to onServer.nextStepOn)
        }

    @Test
    fun `ac55 a change is not lost while the list is on its way`() =
        test { server, applications ->
            server.answer = { json(list(row("v1"))) }
            applications.refresh()
            server.requests.clear()
            val gate = CompletableDeferred<Unit>()
            var onServer = ApplicationStatus.DECIDING
            server.answer = {
                if (it.method == HttpMethod.Patch) {
                    onServer = ApplicationStatus.APPLIED
                    echo(it)
                } else {
                    // The server has read the list before the change.
                    val old = onServer
                    gate.await()
                    json(list(row("v1", old)))
                }
            }
            val refresh = async(UnconfinedTestDispatcher(testScheduler)) { applications.refresh() }
            applications.change("v1", applied)
            assertEquals(emptyList(), dao.changes.value, "The change is on the server before the list is here")
            gate.complete(Unit)
            assertNull(refresh.await())
            assertEquals(ApplicationStatus.APPLIED, status("v1"))
            assertEquals(2, server.requests.count { it.method == HttpMethod.Get })
        }

    @Test
    fun `a vacancy that is gone from the server is gone from the phone`() =
        test { server, applications ->
            server.answer = { json(list(row("v1"), row("v2"))) }
            applications.refresh()
            server.answer = { json("""{"code":"not_found"}""", HttpStatusCode.NotFound) }
            applications.change("v1", applied)
            assertEquals(ApiResult.Failed(ApiFailure.NotFound), applications.load("v2"))
            assertEquals(0 to 0, dao.rows.value.size to dao.changes.value.size)
        }

    @Test
    fun `a deleted vacancy does not come back before the server knows about it`() =
        test { server, applications ->
            server.answer = { json(list(row("v1"), row("v2"))) }
            applications.refresh()
            server.answer = offline
            applications.change("v1", applied)
            applications.delete("v1")
            server.answer = { json(list(row("v1"), row("v2"))) }
            applications.refresh()
            assertEquals(setOf("v2"), dao.rows.value.keys)
            server.requests.clear()
            assertEquals(ApiResult.Failed(ApiFailure.NotFound), applications.load("v1"))
            assertEquals(0, server.requests.size)

            server.answer = { respond("", HttpStatusCode.NoContent) }
            assertNull(applications.push())
            // Nobody needs the status of a deleted application.
            assertEquals(listOf(HttpMethod.Delete), server.requests.map { it.method })
            assertEquals(emptyList(), dao.changes.value)
        }

    @Test
    fun `an answer that was asked for before the deletion does not bring the vacancy back`() =
        test { server, applications ->
            val gate = CompletableDeferred<Unit>()
            var isDeleted = false
            server.answer = {
                if (it.method == HttpMethod.Delete) {
                    isDeleted = true
                    respond("", HttpStatusCode.NoContent)
                } else if (isDeleted && gate.isCompleted) {
                    json("""{"code":"not_found"}""", HttpStatusCode.NotFound)
                } else {
                    gate.await()
                    json(DONE)
                }
            }
            val load = async(UnconfinedTestDispatcher(testScheduler)) { applications.load("v1") }
            applications.delete("v1")
            gate.complete(Unit)
            assertEquals(ApiResult.Failed(ApiFailure.NotFound), load.await())
            assertEquals(0 to 0, dao.rows.value.size to dao.analyses.value.size)
        }

    @Test
    fun `an ended session keeps the changes until there is a new one`() =
        test { server, applications ->
            server.answer = { json("""{"code":"unauthorized"}""", HttpStatusCode.Unauthorized) }
            applications.change("v1", applied)
            assertEquals(ApiFailure.SessionEnded, applications.push())
            assertEquals(1, dao.changes.value.size)
            sessions.save(SESSION.reversed(), ACCOUNT)
            server.answer = echo
            applications.resume()
            assertEquals(emptyList(), dao.changes.value)
        }

    /** Spec 004, FR-10 and AC-40. */
    @Test
    fun `after new criteria every verdict is old until the server sends it again`() =
        test { server, applications ->
            server.answer = { json(list(row("v1"), row("v2"))) }
            applications.refresh()
            server.answer = { json(DONE) }
            applications.load("v1")
            server.answer = offline
            applications.criteriaSaved()
            assertTrue(
                dao.rows.value.values
                    .all { it.isOutdated },
            )
            assertEquals(true, applications.watch("v1").first()?.isOutdated)

            server.answer = { json(list(row("v1"), row("v2"))) }
            applications.refresh()
            assertTrue(
                dao.rows.value.values
                    .none { it.isOutdated },
            )
            // The list says nothing about the facts of the opened analysis.
            assertEquals(true, applications.watch("v1").first()?.isOutdated)
            server.answer = { json(DONE) }
            applications.load("v1")
            assertEquals(false, applications.watch("v1").first()?.isOutdated)
        }

    @Test
    fun `an analysis that starts again hides the old result`() =
        test { server, applications ->
            server.answer = { json(DONE) }
            applications.load("v1")
            applications.startedAgain("v1")
            val opened = applications.watch("v1").first()!!
            assertEquals(VacancyStatus.PROCESSING to null, opened.vacancy!!.let { it.status to it.verdict })
            assertEquals(LINK to null, opened.summary.vacancy.let { it.sourceUrl to it.title })
            // The analysis ends while its screen is closed: only the list knows about it.
            server.answer = { json(list(row("v1"))) }
            applications.refresh()
            assertNull(applications.watch("v1").first()?.vacancy)
        }

    private fun status(id: String) =
        dao.rows.value[id]
            ?.summary
            ?.application
            ?.status

    /** Answers like the server. The rules of the statuses are not important here. */
    private val echo: Answer = { json(Json.encodeToString(row("v1").application.changed(it.patch))) }

    private fun Application.changed(patch: ApplicationPatch) =
        copy(
            status = patch.status ?: status,
            statusChangedAt = patch.changedAt ?: statusChangedAt,
            nextStepOn = (patch.nextStepOn as? Change.To)?.value ?: nextStepOn,
            note = (patch.note as? Change.To)?.value ?: note,
        )

    private val HttpRequestData.patch get() = Json.decodeFromString<ApplicationPatch>((body as TextContent).text)

    private fun test(body: suspend TestScope.(FakeServer, RoomApplicationRepository) -> Unit) =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val server = FakeServer(dispatcher) { error("not used") }
            body(server, repository(server, dispatcher, dao, sessions) { scheduled++ })
        }

    private companion object {
        const val LINK = "https://jobs.example/1"
        const val DONE =
            """{"id":"v1","status":"done","title":"Android Lead","verdict":"stop","source_url":"$LINK",""" +
                """"stop_factors":[{"field":"work_mode","criterion":["remote"]}]}"""
    }
}

private typealias Answer = suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData

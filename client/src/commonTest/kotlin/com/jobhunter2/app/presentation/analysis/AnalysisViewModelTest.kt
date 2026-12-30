package com.jobhunter2.app.presentation.analysis

import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.FakeApplicationDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.data.storage.ApplicationDao
import com.jobhunter2.app.data.storage.RoomApplicationRepository
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.applications.today
import com.jobhunter2.app.domain.outbox.OUTGOING_TEXT_LENGTH
import com.jobhunter2.app.json
import com.jobhunter2.app.list
import com.jobhunter2.app.repository
import com.jobhunter2.app.row
import com.jobhunter2.app.time
import com.jobhunter2.app.viewModelTest
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.testTimeSource
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Spec 003, FR-5, FR-7 and FR-8. */
@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisViewModelTest {
    private val processing = """{"id":"v1","status":"processing"}"""

    // Every finished analysis has the comparison with the CV.
    private val withoutCv = """"cv_match":{"status":"not_started","reason":"no_cv"}"""
    private val done = """{"id":"v1","status":"done","verdict":"fit",$withoutCv}"""
    private val stop = """{"id":"v1","status":"done","verdict":"stop",$withoutCv}"""
    private val siteError =
        """{"id":"v1","status":"page_unavailable","reason":"site_error","source_url":"https://jobs.example/1"}"""
    private val failed = """{"id":"v1","status":"failed","text":"Android developer"}"""
    private val accepted = """{"id":"v1"}"""
    private val applied =
        """{"id":"v1","status":"done","verdict":"fit",""" +
            """"application":{"status":"applied","status_changed_at":"2026-12-25T10:00:00Z"}}"""
    private val now =
        object : Clock {
            override fun now() = time("2026-12-25T10:00:00Z")
        }

    @Test
    fun `asks every 2 seconds and after a minute every 10`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(processing) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            pass(59.seconds)
            assertEquals(30, server.requests.size)
            pass(1.minutes)
            assertEquals(36, server.requests.size)
            assertFalse(viewModel.state.value.isLate)
            pass(10.seconds)
            assertTrue(viewModel.state.value.isLate)
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    @Test
    fun `stops when the result is there`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(processing) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { json(done) }
            pass(5.minutes)
            assertEquals(
                VacancyStatus.DONE,
                viewModel.state.value.vacancy
                    ?.status,
            )
            assertEquals(2, server.requests.size)
        }

    /** AC-50: the criteria could change on another screen. */
    @Test
    fun `a ready analysis is asked for once more when the screen opens again`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(done) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            viewModel.onIntent(AnalysisIntent.Hidden)
            server.answer = { json(stop) }
            viewModel.onIntent(AnalysisIntent.Shown)
            pass(5.minutes)
            assertEquals(
                Verdict.STOP,
                viewModel.state.value.vacancy
                    ?.verdict,
            )
            assertEquals(2, server.requests.size)

            viewModel.onIntent(AnalysisIntent.Hidden)
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(AnalysisIntent.Shown)
            pass(5.minutes)
            assertEquals(null to Verdict.STOP, viewModel.state.value.let { it.failure to it.vacancy?.verdict })
            assertEquals(3, server.requests.size)
        }

    /** Spec 004, AC-10 and AC-36. */
    @Test
    fun `after new criteria the old verdict is out of date until the server answers`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(done) }
            val applications = repository(server, dispatcher)
            val viewModel = viewModel(server, applications)
            viewModel.onIntent(AnalysisIntent.Shown)
            viewModel.onIntent(AnalysisIntent.Hidden)
            server.answer = { throw IOException("no network") }
            applications.criteriaSaved()
            viewModel.onIntent(AnalysisIntent.Shown)
            pass(5.seconds)
            assertEquals(
                true to ApiFailure.ServerSilent,
                viewModel.state.value.let { it.isOutdated to it.failure },
            )
            // Not a new visit to the same criteria: they are still newer than the verdict.
            viewModel.onIntent(AnalysisIntent.Hidden)
            viewModel.onIntent(AnalysisIntent.Shown)
            assertTrue(viewModel.state.value.isOutdated)

            server.answer = { json(stop) }
            pass(3.seconds)
            val state = viewModel.state.value
            assertEquals(
                Triple(false, null, Verdict.STOP),
                Triple(state.isOutdated, state.failure, state.vacancy?.verdict),
            )
            val asked = server.requests.size
            pass(5.minutes)
            assertEquals(asked, server.requests.size)

            viewModel.onIntent(AnalysisIntent.Hidden)
            viewModel.onIntent(AnalysisIntent.Shown)
            assertFalse(viewModel.state.value.isOutdated)
        }

    @Test
    fun `a hidden screen asks nothing`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(processing) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            viewModel.onIntent(AnalysisIntent.Hidden)
            pass(5.minutes)
            assertEquals(1, server.requests.size)
            viewModel.onIntent(AnalysisIntent.Shown)
            assertEquals(2, server.requests.size)
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    @Test
    fun `a silent server gets more tries and keeps the last answer`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(processing) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { throw IOException("no network") }
            pass(3.seconds)
            assertEquals(ApiFailure.ServerSilent, viewModel.state.value.failure)
            assertEquals(
                VacancyStatus.PROCESSING,
                viewModel.state.value.vacancy
                    ?.status,
            )
            server.answer = { json(done) }
            pass(2.seconds)
            assertEquals(null to VacancyStatus.DONE, viewModel.state.value.let { it.failure to it.vacancy?.status })
        }

    @Test
    fun `the end of the session stops until the screen opens again`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json("""{"code":"unauthorized"}""", HttpStatusCode.Unauthorized) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            pass(1.minutes)
            assertEquals(1, server.requests.size)
            assertEquals(ApiFailure.SessionEnded, viewModel.state.value.failure)

            viewModel.onIntent(AnalysisIntent.Hidden)
            server.answer = { json(done) }
            viewModel.onIntent(AnalysisIntent.Shown)
            assertEquals(null to VacancyStatus.DONE, viewModel.state.value.let { it.failure to it.vacancy?.status })
        }

    @Test
    fun `another text starts a new analysis of the same vacancy`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(stop) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            pass(5.minutes)
            server.answer = { json(if (it.method == HttpMethod.Put) accepted else processing) }
            viewModel.onIntent(AnalysisIntent.Replace("Android developer"))
            assertEquals(
                "PUT /vacancies/v1/text",
                server.requests[1].let { "${it.method.value} ${it.url.encodedPath}" },
            )
            viewModel.state.value.let {
                assertEquals(VacancyStatus.PROCESSING, it.vacancy?.status)
                // The old verdict is not about this text, and the two minutes start again.
                assertNull(it.vacancy?.verdict)
                assertFalse(it.isLate)
                assertFalse(it.isBusy)
            }
            server.answer = { json(done) }
            pass(2.seconds)
            assertEquals(
                Verdict.FIT,
                viewModel.state.value.vacancy
                    ?.verdict,
            )
        }

    /** AC-48. */
    @Test
    fun `a lost answer does not hide the analysis that has started`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(siteError) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { if (it.method == HttpMethod.Put) throw IOException("lost") else json(processing) }
            viewModel.onIntent(AnalysisIntent.Replace("Android developer"))
            assertEquals(
                null to VacancyStatus.PROCESSING,
                viewModel.state.value.let { it.failure to it.vacancy?.status },
            )
            assertEquals(1, server.requests.count { it.method == HttpMethod.Put })
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    /** AC-49. */
    @Test
    fun `without a network the vacancy stays as it was and the user knows it`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(siteError) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(AnalysisIntent.Replace("Android developer"))
            pass(10.seconds)
            val silent = ApiFailure.ServerSilent to VacancyStatus.PAGE_UNAVAILABLE
            assertEquals(silent, viewModel.state.value.let { it.failure to it.vacancy?.status })
            // The network is back, but the server has never seen the text.
            server.answer = { json(siteError) }
            pass(10.seconds)
            assertEquals(silent, viewModel.state.value.let { it.failure to it.vacancy?.status })
            assertEquals(1, server.requests.count { it.method == HttpMethod.Put })
            // Everything is quiet until the user acts.
            val asked = server.requests.size
            pass(5.minutes)
            assertEquals(asked, server.requests.size)
        }

    @Test
    fun `a refused text changes nothing`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(siteError) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { json("""{"code":"limit_reached"}""", HttpStatusCode.TooManyRequests) }
            viewModel.onIntent(AnalysisIntent.Replace("Android developer"))
            pass(1.minutes)
            viewModel.state.value.let {
                assertEquals(
                    ApiFailure.LimitReached() to VacancyStatus.PAGE_UNAVAILABLE,
                    it.failure to it.vacancy?.status,
                )
                assertFalse(it.isBusy)
            }
            assertEquals(2, server.requests.size)

            viewModel.onIntent(AnalysisIntent.Replace("a".repeat(OUTGOING_TEXT_LENGTH + 1)))
            assertEquals(ApiFailure.TextTooLong, viewModel.state.value.failure)
            assertEquals(2, server.requests.size)
        }

    /** AC-9. */
    @Test
    fun `a page is loaded again by its link`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(siteError) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { json(if (it.method == HttpMethod.Post) accepted else processing) }
            viewModel.onIntent(AnalysisIntent.Repeat)
            val sent = server.requests[1]
            assertEquals("POST /vacancies", "${sent.method.value} ${sent.url.encodedPath}")
            assertEquals("""{"text":"https://jobs.example/1"}""", sent.body.toByteArray().decodeToString())
            viewModel.state.value.vacancy.let {
                assertEquals("v1" to VacancyStatus.PROCESSING, it?.id to it?.status)
            }
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    @Test
    fun `a failed analysis is repeated with the saved text`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(failed) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { json(if (it.method == HttpMethod.Put) accepted else processing) }
            viewModel.onIntent(AnalysisIntent.Repeat)
            assertEquals(
                """{"text":"Android developer"}""",
                server.requests[1]
                    .body
                    .toByteArray()
                    .decodeToString(),
            )
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    @Test
    fun `a second tap waits for the first one`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(failed) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            val answer = CompletableDeferred<Unit>()
            server.answer = {
                answer.await()
                json(processing)
            }
            viewModel.onIntent(AnalysisIntent.Repeat)
            assertTrue(viewModel.state.value.isBusy)
            viewModel.onIntent(AnalysisIntent.Repeat)
            viewModel.onIntent(AnalysisIntent.Delete)
            assertEquals(2, server.requests.size)
            answer.complete(Unit)
            runCurrent()
            assertFalse(viewModel.state.value.isBusy)
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    @Test
    fun `a deleted vacancy is not asked for any more`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(processing) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { respond("", HttpStatusCode.NoContent) }
            viewModel.onIntent(AnalysisIntent.Delete)
            assertTrue(viewModel.state.value.isDeleted)
            pass(1.minutes)
            assertEquals(listOf(HttpMethod.Get, HttpMethod.Delete), server.requests.map { it.method })
        }

    @Test
    fun `without a network a deleted vacancy is gone at once and the server learns it later`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(done) }
            val applications = repository(server, dispatcher)
            val viewModel = viewModel(server, applications)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(AnalysisIntent.Delete)
            assertEquals(true to null, viewModel.state.value.let { it.isDeleted to it.vacancy })
            server.answer = { respond("", HttpStatusCode.NoContent) }
            applications.resume()
            assertEquals(2, server.requests.count { it.method == HttpMethod.Delete })
            assertNull(applications.push())
            assertEquals(2, server.requests.count { it.method == HttpMethod.Delete })
        }

    @Test
    fun `a vacancy that is gone from the server is gone from the screen`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(failed) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { json("""{"code":"not_found"}""", HttpStatusCode.NotFound) }
            viewModel.onIntent(AnalysisIntent.Repeat)
            assertEquals(ApiFailure.NotFound to null, viewModel.state.value.let { it.failure to it.vacancy })
            viewModel.onIntent(AnalysisIntent.Hidden)
            viewModel.onIntent(AnalysisIntent.Shown)
            assertEquals(ApiFailure.NotFound to null, viewModel.state.value.let { it.failure to it.vacancy })
        }

    /** AC-16, AC-17 and AC-18. */
    @Test
    fun `a decision is made at once and can be taken back`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(stop) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            val step = LocalDate(2026, 12, 28)
            viewModel.onIntent(AnalysisIntent.ChangeStep(step))
            server.answer = { throw IOException("no network") }
            val old = viewModel.state.value.application!!
            viewModel.onIntent(AnalysisIntent.Decide(ApplicationStatus.SKIPPED))
            viewModel.state.value.let {
                assertEquals(ApplicationStatus.SKIPPED to null, it.application?.status to it.application?.nextStepOn)
                assertEquals(Decision(old, ApplicationStatus.SKIPPED), it.decision)
                // The user does not wait for the network, so it is not an error.
                assertNull(it.failure)
            }
            viewModel.onIntent(AnalysisIntent.Undo)
            viewModel.state.value.let {
                assertEquals(ApplicationStatus.DECIDING to step, it.application?.status to it.application?.nextStepOn)
                assertNull(it.decision)
            }
            viewModel.onIntent(AnalysisIntent.ChangeStep(null))
            viewModel.onIntent(AnalysisIntent.Decide(ApplicationStatus.APPLIED))
            assertEquals(
                now.today() + DatePeriod(days = 7),
                viewModel.state.value.application
                    ?.nextStepOn,
            )
            viewModel.onIntent(AnalysisIntent.KeepDecision)
            assertNull(viewModel.state.value.decision)
            viewModel.onIntent(AnalysisIntent.Undo)
            assertEquals(
                ApplicationStatus.APPLIED,
                viewModel.state.value.application
                    ?.status,
            )
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    /** AC-59. */
    @Test
    fun `the same status changes nothing`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(applied) }
            val dao = FakeApplicationDao()
            val viewModel = viewModel(server, repository(server, dispatcher, dao))
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(AnalysisIntent.ChangeStatus(ApplicationStatus.APPLIED))
            assertEquals(emptyList(), dao.changes.value)
            assertNull(
                viewModel.state.value.application
                    ?.nextStepOn,
            )
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    /** FR-15. */
    @Test
    fun `an empty note is no note`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(applied) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { throw IOException("no network") }
            for ((text, note) in listOf(" Ask about the team\n" to "Ask about the team", " \n" to null)) {
                viewModel.onIntent(AnalysisIntent.ChangeNote(text))
                assertEquals(
                    note,
                    viewModel.state.value.application
                        ?.note,
                )
            }
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    /** AC-33 and AC-50: the request can fail before the database of a slow phone answers. */
    @Test
    fun `without a network an analysis that was opened before is not an error`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(done) }
            val fast = FakeApplicationDao()
            val slow =
                object : ApplicationDao by fast {
                    override fun watch(id: String) = fast.watch(id).onStart { delay(1.seconds) }
                }
            val applications = repository(server, dispatcher, slow)
            applications.load("v1")
            server.answer = { throw IOException("no network") }
            val viewModel = viewModel(server, applications, isOnline = false)
            viewModel.onIntent(AnalysisIntent.Shown)
            pass(5.seconds)
            assertEquals(null to Verdict.FIT, viewModel.state.value.let { it.failure to it.vacancy?.verdict })
            assertEquals(2, server.requests.size)
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    /** AC-57. */
    @Test
    fun `without a network an analysis that was never opened still has its application`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(list(row("v1"))) }
            val applications = repository(server, dispatcher)
            applications.refresh()
            server.answer = { throw IOException("no network") }
            val viewModel = viewModel(server, applications, isOnline = false)
            viewModel.onIntent(AnalysisIntent.Shown)
            viewModel.onIntent(AnalysisIntent.ChangeStatus(ApplicationStatus.INTERVIEW))
            viewModel.onIntent(AnalysisIntent.ChangeNote("Ask about the team"))
            viewModel.state.value.let {
                assertEquals(null to true, it.vacancy to it.isOffline)
                assertEquals(
                    ApplicationStatus.INTERVIEW to "Ask about the team",
                    it.application?.status to it.application?.note,
                )
            }
            server.answer = { json(done) }
            pass(3.seconds)
            assertEquals(
                false to VacancyStatus.DONE,
                viewModel.state.value.let { it.isOffline to it.vacancy?.status },
            )
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    /** AC-39. */
    @Test
    fun `a status from the future asks to update the app`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json("""{"id":"v1","status":"queued"}""") }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            pass(1.minutes)
            assertEquals(ApiFailure.AppOutdated, viewModel.state.value.failure)
            assertEquals(1, server.requests.size)
            // It can still be deleted.
            server.answer = { respond("", HttpStatusCode.NoContent) }
            viewModel.onIntent(AnalysisIntent.Delete)
            assertTrue(viewModel.state.value.isDeleted)
        }

    private fun TestScope.viewModel(
        server: FakeServer,
        applications: RoomApplicationRepository = repository(server, UnconfinedTestDispatcher(testScheduler)),
        isOnline: Boolean = true,
    ) = AnalysisViewModel("v1", applications, { isOnline }, testTimeSource, now)

    private fun TestScope.pass(time: Duration) {
        advanceTimeBy(time)
        runCurrent()
    }
}

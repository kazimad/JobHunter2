package com.jobhunter2.app.analysis

import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.json
import com.jobhunter2.app.outbox.OUTGOING_TEXT_LENGTH
import com.jobhunter2.app.viewModelTest
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.testTimeSource
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Spec 003, FR-5, FR-7 and FR-8. */
@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisViewModelTest {
    private val processing = """{"id":"v1","status":"processing"}"""
    private val done = """{"id":"v1","status":"done","verdict":"fit"}"""
    private val stop = """{"id":"v1","status":"done","verdict":"stop"}"""
    private val siteError =
        """{"id":"v1","status":"page_unavailable","reason":"site_error","source_url":"https://jobs.example/1"}"""
    private val failed = """{"id":"v1","status":"failed","text":"Android developer"}"""
    private val accepted = """{"id":"v1"}"""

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
            val criteria = MutableStateFlow(0)
            val viewModel = AnalysisViewModel("v1", server.api(), criteria, testTimeSource)
            viewModel.onIntent(AnalysisIntent.Shown)
            viewModel.onIntent(AnalysisIntent.Hidden)
            criteria.value++
            server.answer = { throw IOException("no network") }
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
    fun `a wrong token stops until the screen opens again`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json("""{"code":"unauthorized"}""", HttpStatusCode.Unauthorized) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            pass(1.minutes)
            assertEquals(1, server.requests.size)
            assertEquals(ApiFailure.WrongToken, viewModel.state.value.failure)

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
                    ApiFailure.LimitReached to VacancyStatus.PAGE_UNAVAILABLE,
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
    fun `a vacancy that is not deleted stays`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(done) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(AnalysisIntent.Delete)
            viewModel.state.value.let {
                assertFalse(it.isDeleted)
                assertEquals(ApiFailure.ServerSilent to Verdict.FIT, it.failure to it.vacancy?.verdict)
            }
            viewModel.onIntent(AnalysisIntent.Hidden)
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

    private fun TestScope.viewModel(server: FakeServer) = AnalysisViewModel("v1", server.api(), time = testTimeSource)

    private fun TestScope.pass(time: Duration) {
        advanceTimeBy(time)
        runCurrent()
    }
}

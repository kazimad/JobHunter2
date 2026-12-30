package com.jobhunter2.app.presentation.analysis

import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.NoMatchReason
import com.jobhunter2.app.FakeApplicationDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.data.storage.RoomApplicationRepository
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.json
import com.jobhunter2.app.repository
import com.jobhunter2.app.viewModelTest
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.testTimeSource
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** The comparison with the CV on the screen of an analysis (spec 006, FR-28, FR-34 and FR-35). The texts are invented. */
@OptIn(ExperimentalCoroutinesApi::class)
class ComparisonTest {
    private val running = vacancy("""{"status":"processing"}""")
    private val ready =
        vacancy(
            """{"status":"done","requirements":[{"importance":"must","answer":"have","vacancy_quote":"Kotlin",""" +
                """"cv_quote":"Kotlin since 2019","vacancy_phrase":"Kotlin and Room"}]}""",
        )
    private val stopped = vacancy("""{"status":"not_started","reason":"stop_factor"}""")
    private val withoutCv = vacancy("""{"status":"not_started","reason":"no_cv"}""")

    /** AC-38. */
    @Test
    fun `the result appears by itself while the screen is visible`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(running) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            pass(1.minutes)
            assertEquals(31, server.requests.size)
            assertEquals(MatchStatus.PROCESSING, viewModel.status)

            viewModel.onIntent(AnalysisIntent.Hidden)
            pass(5.minutes)
            assertEquals(31, server.requests.size)

            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { json(ready) }
            pass(10.seconds)
            assertEquals(MatchStatus.DONE, viewModel.status)
            assertEquals(33, server.requests.size)
            pass(5.minutes)
            assertEquals(33, server.requests.size)
        }

    /** AC-39. */
    @Test
    fun `the quotes from the CV are on the screen but not on the phone`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(ready) }
            val dao = FakeApplicationDao()
            val applications = repository(server, dispatcher, dao)
            val first = viewModel(server, applications)
            first.onIntent(AnalysisIntent.Shown)
            assertEquals("Kotlin since 2019" to true, first.quote to first.state.value.hasCvQuotes)
            assertFalse("2019" in dao.analyses.value.toString())

            server.answer = { throw IOException("no network") }
            val second = viewModel(server, applications)
            second.onIntent(AnalysisIntent.Shown)
            pass(1.minutes)
            assertEquals(MatchStatus.DONE, second.status)
            assertEquals(null to false, second.quote to second.state.value.hasCvQuotes)
            assertEquals(null to null, second.state.value.let { it.failure to it.matchFailure })
            // The screen has promised it.
            server.answer = { json(ready) }
            pass(10.seconds)
            assertEquals("Kotlin since 2019" to true, second.quote to second.state.value.hasCvQuotes)
            val asked = server.requests.size
            pass(5.minutes)
            assertEquals(asked, server.requests.size)
        }

    /** AC-46. */
    @Test
    fun `after a new CV the old answers are gone without a network too`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(ready) }
            val dao = FakeApplicationDao()
            val applications = repository(server, dispatcher, dao)
            val viewModel = viewModel(server, applications)
            viewModel.onIntent(AnalysisIntent.Shown)
            viewModel.onIntent(AnalysisIntent.Hidden)
            server.answer = { throw IOException("no network") }
            applications.cvSaved()
            viewModel.onIntent(AnalysisIntent.Shown)
            assertNull(viewModel.state.value.cvMatch)
            assertFalse("Kotlin" in dao.analyses.value.toString())

            // The network is back, and the user has not left the screen.
            server.answer = { json(withoutCv) }
            pass(10.seconds)
            assertEquals(
                NoMatchReason.NO_CV,
                viewModel.state.value.cvMatch
                    ?.reason,
            )
        }

    /** AC-3 on the phone. */
    @Test
    fun `the button starts a comparison and waits for it`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(stopped) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            pass(5.minutes)
            assertEquals(1, server.requests.size)

            server.answer =
                { if (it.method == HttpMethod.Post) respond("", HttpStatusCode.Accepted) else json(running) }
            viewModel.onIntent(AnalysisIntent.Compare)
            assertEquals(
                "POST /vacancies/v1/cv-match",
                server.requests[1].let { "${it.method.value} ${it.url.encodedPath}" },
            )
            assertEquals(MatchStatus.PROCESSING, viewModel.status)
            assertFalse(viewModel.state.value.isBusy)
            server.answer = { json(ready) }
            // The first minute starts again.
            pass(2.seconds)
            assertEquals(MatchStatus.DONE, viewModel.status)
        }

    /** AC-44. */
    @Test
    fun `a reached limit is next to the button and changes nothing`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(stopped) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = {
                if (it.method == HttpMethod.Post) {
                    json("""{"code":"limit_reached"}""", HttpStatusCode.TooManyRequests)
                } else {
                    json(stopped)
                }
            }
            viewModel.onIntent(AnalysisIntent.Compare)
            pass(5.minutes)
            assertEquals(3, server.requests.size)
            viewModel.state.value.let {
                assertEquals(null to ApiFailure.LimitReached(), it.failure to it.matchFailure)
                assertEquals(NoMatchReason.STOP_FACTOR, it.cvMatch?.reason)
            }
            // A new visit is a new start.
            viewModel.onIntent(AnalysisIntent.Hidden)
            viewModel.onIntent(AnalysisIntent.Shown)
            assertNull(viewModel.state.value.matchFailure)
        }

    /** AC-44. */
    @Test
    fun `a CV that is gone on another phone is seen after the button`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(stopped) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = {
                if (it.method == HttpMethod.Post) {
                    json("""{"code":"no_cv"}""", HttpStatusCode.BadRequest)
                } else {
                    json(withoutCv)
                }
            }
            viewModel.onIntent(AnalysisIntent.Compare)
            viewModel.state.value.let {
                assertEquals(NoMatchReason.NO_CV to null, it.cvMatch?.reason to it.matchFailure)
            }
        }

    /** AC-44. */
    @Test
    fun `a lost answer is a failure only until the server shows that the comparison runs`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(stopped) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(AnalysisIntent.Compare)
            pass(5.seconds)
            viewModel.state.value.let {
                assertEquals(null to ApiFailure.ServerSilent, it.failure to it.matchFailure)
                assertEquals(MatchStatus.NOT_STARTED, it.cvMatch?.status)
            }
            server.answer = { json(running) }
            pass(2.seconds)
            assertEquals(MatchStatus.PROCESSING to null, viewModel.status to viewModel.state.value.matchFailure)
            assertEquals(1, server.requests.count { it.method == HttpMethod.Post })
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    /** AC-44. The server has started, and only then the network is gone. */
    @Test
    fun `a comparison that has started is waited for without a network`() =
        viewModelTest { dispatcher ->
            for (before in listOf(stopped, vacancy("""{"status":"failed"}"""))) {
                val server = FakeServer(dispatcher) { json(before) }
                val viewModel = viewModel(server)
                viewModel.onIntent(AnalysisIntent.Shown)
                server.answer = {
                    if (it.method ==
                        HttpMethod.Post
                    ) {
                        respond("", HttpStatusCode.Accepted)
                    } else {
                        throw IOException("lost")
                    }
                }
                viewModel.onIntent(AnalysisIntent.Compare)
                pass(5.seconds)
                viewModel.state.value.let {
                    assertEquals(MatchStatus.PROCESSING to null, it.cvMatch?.status to it.cvMatch?.reason)
                    assertEquals(null to ApiFailure.ServerSilent, it.failure to it.matchFailure)
                }
                server.answer = { json(ready) }
                pass(2.seconds)
                assertEquals(MatchStatus.DONE to null, viewModel.status to viewModel.state.value.matchFailure)
            }
        }

    /** The old answers and their quotes stay on the screen while the new ones are made (FR-23). */
    @Test
    fun `a repeated comparison keeps the old answers`() =
        viewModelTest { dispatcher ->
            val old = ready.replace(""""requirements"""", """"outdated":true,"requirements"""")
            val server = FakeServer(dispatcher) { json(old) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = {
                if (it.method == HttpMethod.Post) respond("", HttpStatusCode.Accepted) else throw IOException("lost")
            }
            viewModel.onIntent(AnalysisIntent.Compare)
            assertEquals(MatchStatus.PROCESSING to "Kotlin since 2019", viewModel.status to viewModel.quote)
            assertEquals(
                true,
                viewModel.state.value.cvMatch
                    ?.outdated,
            )
            viewModel.onIntent(AnalysisIntent.Hidden)
        }

    /** FR-34. New criteria make the verdict old, and the comparison still runs. */
    @Test
    fun `without a network nothing says that the comparison goes on`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(running) }
            val applications = repository(server, dispatcher)
            val viewModel = viewModel(server, applications)
            viewModel.onIntent(AnalysisIntent.Shown)
            applications.criteriaSaved()
            server.answer = { throw IOException("no network") }
            pass(5.seconds)
            assertEquals(ApiFailure.ServerSilent, viewModel.state.value.matchFailure)
            server.answer = { json("""{"code":"unauthorized"}""", HttpStatusCode.Unauthorized) }
            pass(5.seconds)
            viewModel.state.value.let {
                assertEquals(ApiFailure.SessionEnded to ApiFailure.SessionEnded, it.failure to it.matchFailure)
            }
        }

    @Test
    fun `a lost network does not stop the waiting`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(running) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { throw IOException("no network") }
            pass(10.seconds)
            viewModel.state.value.let {
                assertEquals(null to ApiFailure.ServerSilent, it.failure to it.matchFailure)
                assertEquals(MatchStatus.PROCESSING, it.cvMatch?.status)
            }
            assertTrue(server.requests.size > 3)
            server.answer = { json(running) }
            pass(2.seconds)
            assertNull(viewModel.state.value.matchFailure)
            server.answer = { json(ready) }
            pass(2.seconds)
            assertEquals("Kotlin since 2019", viewModel.quote)
        }

    /** The comparison with quotes and the same one without them are one answer (spec 003, AC-49). */
    @Test
    fun `a failed action stays visible next to a ready comparison`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(ready) }
            val viewModel = viewModel(server)
            viewModel.onIntent(AnalysisIntent.Shown)
            server.answer = { if (it.method == HttpMethod.Put) throw IOException("no network") else json(ready) }
            viewModel.onIntent(AnalysisIntent.Replace("Android developer"))
            pass(10.seconds)
            assertEquals(ApiFailure.ServerSilent, viewModel.state.value.failure)
        }

    private fun vacancy(match: String) = """{"id":"v1","status":"done","verdict":"fit","cv_match":$match}"""

    private val AnalysisViewModel.status get() = state.value.cvMatch?.status

    private val AnalysisViewModel.quote
        get() =
            state.value.cvMatch
                ?.requirements
                ?.single()
                ?.cvQuote

    private fun TestScope.viewModel(
        server: FakeServer,
        applications: RoomApplicationRepository = repository(server, UnconfinedTestDispatcher(testScheduler)),
    ) = AnalysisViewModel("v1", applications, { true }, testTimeSource)

    private fun TestScope.pass(time: Duration) {
        advanceTimeBy(time)
        runCurrent()
    }
}

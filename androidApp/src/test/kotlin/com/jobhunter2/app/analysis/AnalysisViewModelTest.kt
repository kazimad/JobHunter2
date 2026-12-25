package com.jobhunter2.app.analysis

import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.json
import com.jobhunter2.app.viewModelTest
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.testTimeSource
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Spec 003, FR-7. */
@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisViewModelTest {
    private val processing = """{"id":"v1","status":"processing"}"""
    private val done = """{"id":"v1","status":"done","verdict":"fit"}"""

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

            viewModel.onIntent(AnalysisIntent.Hidden)
            viewModel.onIntent(AnalysisIntent.Shown)
            assertEquals(2, server.requests.size)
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

    private fun TestScope.viewModel(server: FakeServer) = AnalysisViewModel("v1", server.api(), testTimeSource)

    private fun TestScope.pass(time: Duration) {
        advanceTimeBy(time)
        runCurrent()
    }
}

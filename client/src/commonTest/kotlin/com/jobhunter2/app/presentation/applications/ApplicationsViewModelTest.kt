package com.jobhunter2.app.presentation.applications

import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.FakeOutgoingDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.appScope
import com.jobhunter2.app.data.outbox.OutgoingRow
import com.jobhunter2.app.data.outbox.RoomOutbox
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.json
import com.jobhunter2.app.list
import com.jobhunter2.app.repository
import com.jobhunter2.app.row
import com.jobhunter2.app.time
import com.jobhunter2.app.viewModelTest
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

/** Spec 003, FR-27. */
@OptIn(ExperimentalCoroutinesApi::class)
class ApplicationsViewModelTest {
    private var now = time("2026-12-25T10:00:00Z")
    private val outgoing = FakeOutgoingDao()
    private val clock =
        object : Clock {
            override fun now() = now
        }

    @Test
    fun `a quiet list is asked for once`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(list(row("v1"))) }
            val viewModel = viewModel(server, dispatcher)
            viewModel.onIntent(ApplicationsIntent.Shown)
            pass(5.minutes)
            assertEquals(1, server.requests.size)
            assertEquals(listOf("v1"), viewModel.keys)
            assertEquals(now to null, viewModel.state.value.let { it.refreshedAt to it.failure })
            viewModel.onIntent(ApplicationsIntent.Hidden)
        }

    @Test
    fun `a running analysis is asked for every 5 seconds while the list is visible`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(list(row("v1", vacancy = VacancyStatus.PROCESSING))) }
            val viewModel = viewModel(server, dispatcher)
            viewModel.onIntent(ApplicationsIntent.Shown)
            pass(14.seconds)
            assertEquals(3, server.requests.size)
            viewModel.onIntent(ApplicationsIntent.Hidden)
            pass(1.minutes)
            assertEquals(3, server.requests.size)
            server.answer = { json(list(row("v1"))) }
            viewModel.onIntent(ApplicationsIntent.Shown)
            pass(1.minutes)
            assertEquals(4, server.requests.size)
            viewModel.onIntent(ApplicationsIntent.Hidden)
        }

    /** AC-44. */
    @Test
    fun `without a network the list stays and its time is old`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(list(row("v1"))) }
            val viewModel = viewModel(server, dispatcher)
            viewModel.onIntent(ApplicationsIntent.Shown)
            val before = now
            now += 1.days
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(ApplicationsIntent.Refresh)
            viewModel.state.value.let {
                assertEquals(before to ApiFailure.ServerSilent, it.refreshedAt to it.failure)
                assertFalse(it.isRefreshing)
            }
            assertEquals(listOf("v1"), viewModel.keys)
            // The server can come back without a gesture.
            server.answer = { json(list(row("v1"), row("v2"))) }
            pass(6.seconds)
            assertEquals(now to null, viewModel.state.value.let { it.refreshedAt to it.failure })
            assertEquals(setOf("v1", "v2"), viewModel.keys.toSet())
            viewModel.onIntent(ApplicationsIntent.Hidden)
        }

    @Test
    fun `what waits is sent when the server is back or the user asks`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { throw IOException("no network") }
            val viewModel = viewModel(server, dispatcher)
            viewModel.onIntent(ApplicationsIntent.Shown)

            suspend fun wait(key: String) =
                outgoing.insert(OutgoingRow(key, "text", now.toEpochMilliseconds(), OutgoingStatus.SERVER_SILENT))
            val (first, second) = List(2) { Uuid.random().toString() }
            wait(first)
            server.answer = { json(if (it.method == HttpMethod.Post) """{"id":"v1"}""" else list(row("v1"))) }
            pass(6.seconds)
            assertEquals(OutgoingStatus.SENT, outgoing.find(first)?.status)
            wait(second)
            viewModel.onIntent(ApplicationsIntent.Refresh)
            assertEquals(OutgoingStatus.SENT, outgoing.find(second)?.status)
            viewModel.onIntent(ApplicationsIntent.Hidden)
        }

    /** AC-56. */
    @Test
    fun `a list that has never come is not an empty list`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json("""{"code":"unauthorized"}""", HttpStatusCode.Unauthorized) }
            val viewModel = viewModel(server, dispatcher)
            viewModel.onIntent(ApplicationsIntent.Shown)
            pass(1.minutes)
            assertEquals(1, server.requests.size)
            viewModel.state.value.let {
                assertEquals(ApiFailure.SessionEnded to emptyList(), it.failure to it.sections)
                assertNull(it.refreshedAt)
            }
            server.answer = { json(list()) }
            viewModel.onIntent(ApplicationsIntent.Refresh)
            assertNotNull(viewModel.state.value.refreshedAt)
            viewModel.onIntent(ApplicationsIntent.Hidden)
        }

    @Test
    fun `a second gesture waits for the first one`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(list()) }
            val viewModel = viewModel(server, dispatcher)
            val gate = CompletableDeferred<Unit>()
            server.answer = {
                gate.await()
                json(list())
            }
            repeat(2) { viewModel.onIntent(ApplicationsIntent.Refresh) }
            assertTrue(viewModel.state.value.isRefreshing)
            gate.complete(Unit)
            runCurrent()
            assertFalse(viewModel.state.value.isRefreshing)
            assertEquals(1, server.requests.size)
        }

    @Test
    fun `the next day the sections are new`() =
        viewModelTest { dispatcher ->
            outgoing.insert(OutgoingRow("unsent", "text", now.toEpochMilliseconds()))
            val server = FakeServer(dispatcher) { json(list(row("v1", step = "2026-12-26"))) }
            val viewModel = viewModel(server, dispatcher)
            viewModel.onIntent(ApplicationsIntent.Shown)
            assertEquals(
                listOf(SectionKind.DECIDING),
                viewModel.state.value.sections
                    ?.map { it.kind },
            )
            viewModel.onIntent(ApplicationsIntent.Hidden)
            now += 1.days
            viewModel.onIntent(ApplicationsIntent.Shown)
            assertEquals(
                listOf(SectionKind.TODAY, SectionKind.DECIDING),
                viewModel.state.value.sections
                    ?.map { it.kind },
            )
            viewModel.onIntent(ApplicationsIntent.Hidden)
        }

    private val ApplicationsViewModel.keys
        get() =
            state.value.sections
                .orEmpty()
                .flatMap { it.rows }
                .map { it.key }

    private fun TestScope.viewModel(server: FakeServer, dispatcher: CoroutineContext): ApplicationsViewModel {
        val applications = repository(server, dispatcher, clock = clock)
        val outbox = RoomOutbox(outgoing, server.api(), applications, appScope(dispatcher), { true }, { }, clock)
        return ApplicationsViewModel(applications, outbox, clock)
    }

    private fun TestScope.pass(time: Duration) {
        advanceTimeBy(time)
        runCurrent()
    }
}

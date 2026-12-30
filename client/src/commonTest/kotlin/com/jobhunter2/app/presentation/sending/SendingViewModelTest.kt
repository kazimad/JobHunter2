package com.jobhunter2.app.presentation.sending

import com.jobhunter2.app.FakeOutgoingDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.appScope
import com.jobhunter2.app.data.outbox.RoomOutbox
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.json
import com.jobhunter2.app.repository
import com.jobhunter2.app.viewModelTest
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SendingViewModelTest {
    private val dao = FakeOutgoingDao()

    @Test
    fun `the screen follows the vacancy until the server accepts it`() =
        viewModelTest { dispatcher ->
            val answer = """{"code":"limit_reached","opens_at":"2026-12-27T00:00:00Z"}"""
            val server = FakeServer(dispatcher) { json(answer, HttpStatusCode.TooManyRequests) }
            val outbox = outbox(server, dispatcher)
            val viewModel = SendingViewModel(outbox.add("text"), outbox)
            val opensAt = Instant.parse("2026-12-27T00:00:00Z")
            assertEquals(SendingState(OutgoingStatus.LIMIT_REACHED, opensAt = opensAt), viewModel.state.value)

            server.answer = { json("""{"id":"v1"}""", HttpStatusCode.Accepted) }
            viewModel.onIntent(SendingIntent.Again)
            assertEquals(SendingState(OutgoingStatus.SENT, vacancyId = "v1"), viewModel.state.value)
        }

    @Test
    fun `a deleted vacancy closes the screen`() =
        viewModelTest { dispatcher ->
            val outbox = outbox(FakeServer(dispatcher) { json("", HttpStatusCode.BadGateway) }, dispatcher)
            val viewModel = SendingViewModel(outbox.add("text"), outbox)
            viewModel.onIntent(SendingIntent.Delete)
            assertTrue(viewModel.state.value.isDeleted)
            assertEquals(emptyList(), dao.rows.value)
            // The screen stops waiting for the row before the test ends.
            advanceTimeBy(3.seconds)
        }

    /** After "Share" the screen may be there before the row. */
    @Test
    fun `a missing vacancy is not an error at once`() =
        viewModelTest { dispatcher ->
            val outbox = outbox(FakeServer(dispatcher) { json("""{"id":"v1"}""") }, dispatcher)
            val early = SendingViewModel("0197a3c2-0000-7000-8000-000000000001", outbox)
            val never = SendingViewModel("another", outbox)
            advanceTimeBy(1.seconds)
            outbox.add("text", "0197a3c2-0000-7000-8000-000000000001")
            assertEquals("v1", early.state.value.vacancyId)
            assertFalse(never.state.value.isGone)
            advanceTimeBy(2.seconds)
            runCurrent()
            assertTrue(never.state.value.isGone)
        }

    private fun TestScope.outbox(server: FakeServer, context: CoroutineContext) =
        RoomOutbox(dao, server.api(), repository(server, context), appScope(context), { true }, { })
}

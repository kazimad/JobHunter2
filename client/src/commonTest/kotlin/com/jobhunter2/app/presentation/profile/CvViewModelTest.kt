package com.jobhunter2.app.presentation.profile

import androidx.lifecycle.viewModelScope
import com.jobhunter2.api.ContactKind
import com.jobhunter2.app.FakeOldAnswers
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.PROFILE
import com.jobhunter2.app.data.profile.ServerProfileRepository
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.outbox.OUTGOING_TEXT_LENGTH
import com.jobhunter2.app.json
import com.jobhunter2.app.viewModelTest
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

/** Spec 004, FR-12 to FR-17. The CV is invented. */
@OptIn(ExperimentalCoroutinesApi::class)
class CvViewModelTest {
    private val saved =
        """{"cv":"Android developer, Kraków","updated_at":"2026-12-25T10:00:00Z","removed_from_cv":["phone","email"]}"""

    /** The comparisons on the phone are about the old CV then (spec 006, FR-35). */
    private val answers = FakeOldAnswers()

    /** AC-31. */
    @Test
    fun `after a save the field has what the server keeps`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(PROFILE) }
            val viewModel = CvViewModel(ServerProfileRepository(server.api(), answers))
            viewModel.onIntent(CvIntent.Load)
            assertEquals(CvState(isLoaded = true, texts = 1), viewModel.state.value)

            server.answer = { json(saved) }
            viewModel.onIntent(CvIntent.Save("Android developer, Kraków, +48 600 100 200"))
            val answer = CvAnswer.Saved(listOf(ContactKind.PHONE, ContactKind.EMAIL))
            assertEquals(
                CvState(isLoaded = true, saved = "Android developer, Kraków", texts = 2, answer = answer),
                viewModel.state.value,
            )
            assertEquals("""{"cv":"Android developer, Kraków, +48 600 100 200"}""", server.lastBody())
            assertEquals(1, answers.newCvs)
        }

    /** AC-19. */
    @Test
    fun `deleting sends null and empties the field`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(saved) }
            val viewModel = CvViewModel(ServerProfileRepository(server.api(), answers))
            viewModel.onIntent(CvIntent.Load)
            assertEquals("Android developer, Kraków" to 1, viewModel.state.value.shown)

            server.answer = { json(PROFILE) }
            viewModel.onIntent(CvIntent.Delete)
            assertEquals("""{"cv":null}""", server.lastBody())
            assertEquals(CvState(isLoaded = true, texts = 2, answer = CvAnswer.Deleted), viewModel.state.value)
            assertEquals(1, answers.newCvs)
        }

    /** AC-17 and FR-11. */
    @Test
    fun `a failure keeps the text in the field and the old CV`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(saved) }
            val viewModel = CvViewModel(ServerProfileRepository(server.api(), answers))
            viewModel.onIntent(CvIntent.Load)
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(CvIntent.Save("A new text"))
            assertEquals(ApiFailure.ServerSilent, viewModel.state.value.failure)
            server.answer = { json("""{"code":"text_too_long"}""", HttpStatusCode.UnprocessableEntity) }
            viewModel.onIntent(CvIntent.Save("A new text"))
            assertEquals(ApiFailure.TextTooLong, viewModel.state.value.failure)
            assertEquals("Android developer, Kraków" to 1, viewModel.state.value.shown)

            viewModel.onIntent(CvIntent.Save("x".repeat(OUTGOING_TEXT_LENGTH + 1)))
            assertEquals(ApiFailure.TextTooLong, viewModel.state.value.failure)
            assertEquals(3, server.requests.size)
            // Only the lost answer counts: the server can have the new CV.
            assertEquals(1, answers.newCvs)
        }

    /** AC-46. */
    @Test
    fun `leaving the screen does not stop the saving`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(saved) }
            val viewModel = CvViewModel(ServerProfileRepository(server.api(), answers))
            viewModel.onIntent(CvIntent.Load)
            server.answer = {
                delay(1.seconds)
                json(PROFILE)
            }
            viewModel.onIntent(CvIntent.Delete)
            viewModel.viewModelScope.cancel()
            assertEquals(0, answers.newCvs)
            advanceTimeBy(2.seconds)
            assertEquals(1, answers.newCvs)
        }

    /** The user comes back from the sign-in. */
    @Test
    fun `coming back does not replace the text`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(saved) }
            val viewModel = CvViewModel(ServerProfileRepository(server.api(), answers))
            viewModel.onIntent(CvIntent.Load)
            server.answer = { json("""{"code":"unauthorized"}""", HttpStatusCode.Unauthorized) }
            viewModel.onIntent(CvIntent.Save("A new text"))
            assertEquals(ApiFailure.SessionEnded, viewModel.state.value.failure)
            viewModel.onIntent(CvIntent.Load)
            assertNull(viewModel.state.value.failure)
            assertEquals("Android developer, Kraków" to 1, viewModel.state.value.shown)
        }

    /** The field of the screen takes the text only when the number grows, so the same number means that the text of the user stays. */
    private val CvState.shown get() = saved to texts

    private suspend fun FakeServer.lastBody() =
        requests
            .last()
            .body
            .toByteArray()
            .decodeToString()
}

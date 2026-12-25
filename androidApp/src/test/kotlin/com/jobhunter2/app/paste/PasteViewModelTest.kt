package com.jobhunter2.app.paste

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.saveable.SaverScope
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.json
import com.jobhunter2.app.viewModelTest
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class PasteViewModelTest {
    @Test
    fun `an accepted text gives the id of the vacancy`() =
        viewModelTest {
            val viewModel = PasteViewModel(FakeServer { json("""{"id":"v1"}""", HttpStatusCode.Accepted) }.api())
            viewModel.onIntent(PasteIntent.Submit("text"))
            assertEquals(PasteState(vacancyId = "v1"), viewModel.state.value)
        }

    @Test
    fun `a failure stays until the text changes`() =
        viewModelTest {
            val viewModel =
                PasteViewModel(FakeServer { json("""{"code":"text_too_short"}""", HttpStatusCode.BadRequest) }.api())
            viewModel.onIntent(PasteIntent.Submit("text"))
            assertEquals(PasteState(failure = ApiFailure.TextTooShort), viewModel.state.value)
            viewModel.onIntent(PasteIntent.Edit)
            assertEquals(PasteState(), viewModel.state.value)
        }

    @Test
    fun `the same text has the same key and another text a new one`() =
        viewModelTest {
            val server = FakeServer { throw IOException("the answer is lost") }
            val viewModel = PasteViewModel(server.api())
            for (text in listOf("text", "text", "another")) viewModel.onIntent(PasteIntent.Submit(text))
            val (first, second, third) = server.requests.map { it.headers["Idempotency-Key"] }
            assertEquals(first, second)
            assertNotEquals(first, third)
        }

    @Test
    fun `a double tap sends once`() =
        viewModelTest { dispatcher ->
            val gate = CompletableDeferred<Unit>()
            val server =
                FakeServer(dispatcher) {
                    gate.await()
                    json("""{"id":"v1"}""")
                }
            val viewModel = PasteViewModel(server.api())
            repeat(2) { viewModel.onIntent(PasteIntent.Submit("text")) }
            assertEquals(PasteState(isSending = true), viewModel.state.value)
            gate.complete(Unit)
            assertEquals("v1", viewModel.state.value.vacancyId)
            assertEquals(1, server.requests.size)
        }

    @Test
    fun `the longest allowed vacancy is saved and a huge text is not`() {
        val vacancy = "x".repeat(20_000)
        assertEquals(vacancy, save(vacancy))
        assertNull(save("x".repeat(100_001)))
    }

    private fun save(text: String): String? = with(VacancyTextSaver) { SaverScope { true }.save(TextFieldState(text)) }
}

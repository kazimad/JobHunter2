package com.jobhunter2.app.paste

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.saveable.SaverScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PasteViewModelTest {
    private val viewModel = PasteViewModel()

    @Test
    fun `the message stays until the text changes`() {
        assertFalse(viewModel.state.value.notConnected)
        viewModel.onIntent(PasteIntent.Submit)
        assertTrue(viewModel.state.value.notConnected)
        viewModel.onIntent(PasteIntent.Edit)
        assertFalse(viewModel.state.value.notConnected)
    }

    @Test
    fun `the longest allowed vacancy is saved and a huge text is not`() {
        val vacancy = "x".repeat(20_000)
        assertEquals(vacancy, save(vacancy))
        assertNull(save("x".repeat(100_001)))
    }

    private fun save(text: String): String? = with(VacancyTextSaver) { SaverScope { true }.save(TextFieldState(text)) }
}

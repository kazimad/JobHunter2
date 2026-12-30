package com.jobhunter2.app.presentation.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.saveable.SaverScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VacancyTextSaverTest {
    @Test
    fun `the longest allowed vacancy is saved and a huge text is not`() {
        val vacancy = "x".repeat(20_000)
        assertEquals(vacancy, save(vacancy))
        assertNull(save("x".repeat(100_001)))
    }

    private fun save(text: String): String? = with(VacancyTextSaver) { SaverScope { true }.save(TextFieldState(text)) }
}

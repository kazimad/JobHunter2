package com.jobhunter2.app.presentation.analysis

import com.jobhunter2.app.R
import com.jobhunter2.app.presentation.analysis.Word
import kotlin.test.Test
import kotlin.test.assertEquals

class PhoneWordsTest {
    /** The iPhone finds the same texts by their names (ADR-039). */
    @Test
    fun `every word is the text with its name`() {
        for (word in Word.entries) assertEquals(R.string::class.java.getField(word.key).getInt(null), word.id, word.key)
    }
}

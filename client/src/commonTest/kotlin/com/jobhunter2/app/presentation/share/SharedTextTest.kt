package com.jobhunter2.app.presentation.share

import com.jobhunter2.app.presentation.navigation.Paste
import com.jobhunter2.app.presentation.navigation.Sending
import com.jobhunter2.app.presentation.paste.PasteProblem
import kotlin.test.Test
import kotlin.test.assertEquals

/** Spec 002, FR-1 and AC-38. */
class SharedTextTest {
    @Test
    fun `any text goes to the server`() {
        for (text in listOf("https://jobs.example.com", "short", "x".repeat(40_000))) {
            assertEquals(Sending("key"), screenFor(text, "key"))
        }
    }

    @Test
    fun `without a text there is a field for it`() {
        for (text in listOf(null, "", " \n")) {
            assertEquals(Paste(problem = PasteProblem.NOTHING_SHARED), screenFor(text, "key"))
        }
    }

    @Test
    fun `a huge text is not sent`() =
        assertEquals(Paste(problem = PasteProblem.SHARED_TOO_LONG), screenFor("x".repeat(40_001), "key"))
}

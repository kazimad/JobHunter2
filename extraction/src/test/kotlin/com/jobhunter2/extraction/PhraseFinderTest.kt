package com.jobhunter2.extraction

import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.analysis.Requirement
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Spec 006, FR-31 and AC-43. The texts are invented. */
class PhraseFinderTest {
    @Test
    fun `a phrase is a line or a sentence without the sign of a list`() {
        val text =
            """
            Our bakery has an app.
            - You write tests (unit, integration, UI)
            • Node.js 20, e.g. Fastify; 3.5 years of Docker. Good English
            """.trimIndent()
        assertEquals("You write tests (unit, integration, UI)", phrase(text, "integration"))
        assertEquals("3.5 years of Docker.", phrase(text, "Docker"))
        assertEquals("Node.js 20, e.g. Fastify;", phrase(text, "Fastify"))
        assertEquals("Good English", phrase(text, "English"))
    }

    @Test
    fun `a page in one line has the signs of the list as borders`() =
        assertEquals("Git and Docker", phrase("What we need: • Kotlin • Git and Docker • Rust", "Docker"))

    @Test
    fun `the phrase with the other requirements wins over the title`() {
        val text =
            """
            Senior Android Developer
            Millions of people use our Android app.
            Android, Kotlin and Coroutines
            Android tablets
            """.trimIndent()
        assertEquals("Android, Kotlin and Coroutines", phrase(text, "Android", "Kotlin", "Coroutines"))
        assertEquals("Senior Android Developer", phrase(text, "Android"))
    }

    @Test
    fun `a phrase that says nothing more is left out`() {
        val text = "- Kotlin;\nJava and Kotlin/Native\nGood knowledge of\nRoom"
        assertNull(phrase(text, "Kotlin"))
        assertNull(phrase(text, "knowledge of Room"))
        assertNull(phrase(text, "Go"))
    }

    /** The quote of the model has plain letters and other spaces. */
    @Test
    fun `the phrase keeps the letters of the vacancy`() =
        assertEquals("Znajomość Kotlina i Gita", phrase("Znajomość\u00a0Kotlina i  Gita", "Znajomosc Kotlina"))

    @Test
    fun `a long phrase is cut around the quote by whole words`() {
        val words = (1..700).joinToString(" ") { "word$it" }
        for (quote in listOf("word1", "word4", "word350", "word351 word352", "word699", "word700")) {
            val phrase = phrase(words, quote).orEmpty()
            assertTrue(phrase.length in 250..300, "$quote: ${phrase.length}")
            assertTrue(quote in QuoteFinder(phrase.trim('…')), quote)
            assertEquals(quote != "word1" && quote != "word4", phrase.startsWith("…"), quote)
            assertEquals("word69" !in quote && quote != "word700", phrase.endsWith("…"), quote)
            assertContains(" $words ", " ${phrase.trim('…')} ")
        }
        // Without spaces there is no place to cut.
        val tags = (1..2000).joinToString(",") { "tag$it" }
        assertNull(phrase("long line with words ".repeat(20) + "skills:$tags,Kotlin", "Kotlin"))
        // Nothing fits around it.
        val long = (1..60).joinToString(" ") { "word$it" }
        assertNull(phrase("start $long end", long))
    }

    private fun phrase(text: String, vararg quotes: String): String? {
        val rows = quotes.map { Requirement(Importance.MUST, MatchAnswer.MISSING, it) }
        return PhraseFinder(text).addTo(rows).first().vacancyPhrase
    }
}

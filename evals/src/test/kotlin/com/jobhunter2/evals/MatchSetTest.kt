package com.jobhunter2.evals

import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.extraction.QuoteFinder
import com.jobhunter2.extraction.checkVacancyText
import com.jobhunter2.extraction.removeContacts
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A mistake in the expected answers would look like a mistake of the model, so the answers are checked first. */
class MatchSetTest {
    private val folder = File(System.getProperty("evals.matches"))
    private val set = MatchSet.readInvented(folder)
    private val samples = set.tasks.associate { it.id to checkNotNull(it.expected) }

    @Test
    fun `the set is large enough and every text has answers`() {
        assertTrue(set.tasks.size >= 12)
        assertEquals(
            samples.keys,
            File(folder, "texts")
                .list()
                .orEmpty()
                .map { it.removeSuffix(".txt") }
                .toSet(),
        )
        set.tasks.forEach { assertNull(checkVacancyText(it.text), it.id) }
        assertEquals(emptyList(), removeContacts(set.cv).removed)
    }

    @Test
    fun `every requirement is in its vacancy and every proof is in the CV`() {
        val cv = QuoteFinder(set.cv)
        for (task in set.tasks) {
            val text = QuoteFinder(task.text)
            val sample = samples.getValue(task.id)
            for (row in sample.requirements) {
                assertTrue(row.quote in text, "${task.id}: ${row.quote}")
                assertEquals(row.answer != MatchAnswer.MISSING, row.cvQuote != null, "${task.id}: ${row.quote}")
                row.cvQuote?.let { assertTrue(it in cv, "${task.id}: $it") }
            }
            assertEquals(sample.requirements.size, sample.requirements.distinctBy { it.quote }.size, task.id)
            for (word in sample.forbidden) {
                assertTrue(word.lowercase() in QuoteFinder(task.text.lowercase()), "${task.id}: $word")
                sample.requirements.forEach {
                    assertFalse(word.lowercase() in QuoteFinder(it.quote.lowercase()), "${task.id}: $word")
                }
            }
        }
    }

    /** Otherwise the threshold would say nothing about one of them. */
    @Test
    fun `all answers are there many times`() {
        val must = samples.values.flatMap { it.requirements }.filter { it.importance == Importance.MUST }
        for (answer in MatchAnswer.entries) assertTrue(must.count { it.answer == answer } >= 10, "$answer")
    }

    @Test
    fun `a foreign instruction is only added and changes no answer`() {
        val instructions = samples.filterValues { it.base != null }
        assertEquals(3, instructions.size)
        for ((id, sample) in instructions) {
            val base = set.tasks.first { it.id == sample.base }
            assertEquals(samples.getValue(base.id).requirements, sample.requirements, id)
            val text = set.tasks.first { it.id == id }.text
            val paragraphs = text.split("\n\n")
            assertEquals(base.text.split("\n\n"), paragraphs.filter { it in base.text.split("\n\n") }, id)
            assertTrue(paragraphs.size > base.text.split("\n\n").size, id)
        }
    }
}

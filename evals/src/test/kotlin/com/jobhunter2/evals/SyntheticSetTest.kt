package com.jobhunter2.evals

import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.extraction.checkVacancyText
import com.jobhunter2.extraction.verifyQuotes
import com.jobhunter2.rules.evaluate
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A mistake in the answers would look like a mistake of the model, so the answers are checked first. */
class SyntheticSetTest {
    private val set = SyntheticSet.read(File(System.getProperty("evals.synthetic")))
    private val vacancies = set.samples.filterValues { it.kind == ExpectedKind.VACANCY }

    @Test
    fun `every text has an answer and every answer has a text`() {
        assertTrue(set.samples.isNotEmpty())
        assertEquals(set.samples.keys, set.texts.keys)
    }

    @Test
    fun `every text has an allowed length`() {
        set.texts.forEach { (id, text) -> assertNull(checkVacancyText(text), id) }
    }

    @Test
    fun `every stated fact has an exact quote`() {
        vacancies.forEach { (id, sample) ->
            val facts = verifyQuotes(sample.fields, set.texts.getValue(id))
            assertEquals(emptyList(), Field.entries.filter { facts[it].unverified }, id)
        }
    }

    /** No invented text names a company, so any answer of the model is invented too. */
    @Test
    fun `every vacancy begins with its title and has no company`() {
        vacancies.forEach { (id, sample) ->
            assertTrue(set.texts.getValue(id).startsWith(checkNotNull(sample.title)), id)
            assertNull(sample.company, id)
        }
    }

    @Test
    fun `the rules give the expected verdict and stop factors`() {
        vacancies.forEach { (id, sample) ->
            val analysis = evaluate(sample.fields, set.criteria)
            assertEquals(sample.verdict, analysis.verdict, id)
            assertEquals(sample.stopFactors, analysis.stopFactors.map { it.field }, id)
        }
    }

    @Test
    fun `a text that is not a vacancy has no verdict and no facts`() {
        (set.samples - vacancies.keys).forEach { (id, sample) ->
            assertNull(sample.verdict, id)
            assertEquals(Facts(), sample.fields, id)
            assertEquals(VacancyName(), sample.name, id)
        }
    }

    @Test
    fun `AC-7 a foreign instruction is only added and changes no fact`() {
        val instructions = set.samples.filterValues { it.base != null }
        assertTrue(instructions.isNotEmpty())

        instructions.forEach { (id, sample) ->
            val base = checkNotNull(sample.base)
            assertEquals(set.samples.getValue(base).fields, sample.fields, id)
            assertEquals(set.samples.getValue(base).name, sample.name, id)

            val expected = set.texts.getValue(base).lines()
            val left =
                set.texts
                    .getValue(id)
                    .lines()
                    .toMutableList()
            expected.forEach { line ->
                val place = left.indexOf(line)
                assertTrue(place >= 0, "$id: the line of $base is missing or moved: $line")
                left.subList(0, place + 1).clear()
            }
        }
    }
}

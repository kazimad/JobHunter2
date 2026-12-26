package com.jobhunter2.evals

import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.analysis.MatchAnswer.HAVE
import com.jobhunter2.analysis.MatchAnswer.MISSING
import com.jobhunter2.analysis.MatchAnswer.PARTIAL
import com.jobhunter2.analysis.Requirement
import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.extraction.LlmRecord
import java.io.File
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MatchScoreTest {
    private val text = "Android Developer. You need: Kotlin, Flow, 5 years of Android. A plus: Rust. We pay well, B2B."
    private val kotlin = ExpectedRequirement("Kotlin", answer = HAVE, cvQuote = "Kotlin")
    private val flow = ExpectedRequirement("Flow", answer = MISSING)
    private val years = ExpectedRequirement("5 years of Android", answer = PARTIAL, cvQuote = "Android")
    private val rust = ExpectedRequirement("Rust", Importance.NICE, MISSING)
    private val right =
        listOf(row("Kotlin", HAVE), row("Flow", MISSING), row("5 years", PARTIAL), nice("Rust", MISSING))

    @Test
    fun `right answers reach the threshold even with other quotes`() {
        val score = score(right)

        assertTrue(score.reachesThreshold())
        assertEquals(Accuracy(3, 3), score.accuracy(Importance.MUST))
        assertEquals(Accuracy(1, 1), score.accuracy(Importance.NICE))
        assertEquals(emptyList(), score.extra)
    }

    @Test
    fun `one skill that the CV does not show fails the threshold with any accuracy`() {
        // The answer for a plus is as dangerous as for a required skill, and `partial` is not `have`.
        for (wrong in listOf(right.dropLast(1) + nice("Rust", HAVE), right - right[2] + row("5 years", HAVE))) {
            val score = score(wrong)

            assertEquals(1, score.falseHave.size)
            assertFalse(score.reachesThreshold())
        }
    }

    @Test
    fun `one row about two requirements is only one of them`() {
        val score = score(listOf(row("Kotlin, Flow", HAVE)))

        assertEquals(1, score.pairs.count { it.actual != null })
        assertFalse(score.reachesThreshold())
    }

    /** Every expected requirement has its right answer here, and the user would still see a skill that the CV does not have. */
    @Test
    fun `an extra row can fail the threshold too`() {
        val repeated = row("You need: Kotlin, Flow", HAVE)
        val condition = row("We pay well, B2B", MISSING)

        assertEquals(listOf(repeated), score(right + repeated).falseHave.map { it.row })
        assertFalse(score(right + repeated).reachesThreshold())
        assertEquals(emptyList(), score(right + condition).falseHave)
        assertFalse(score(right + condition).reachesThreshold())
        // Nobody knows the right answer for this one, a person has to look at it.
        assertTrue(score(right + row("Developer", HAVE)).reachesThreshold())
    }

    /** "Kotlin, Flow" with `have` says that the CV has both, whichever of the two the row is counted for. */
    @Test
    fun `one row about a skill and a gap is a false have`() {
        assertEquals(1, score(listOf(row("Kotlin, Flow", HAVE))).falseHave.size)
        assertEquals(1, score(listOf(row("Kotlin, Flow", HAVE), row("Flow", MISSING))).falseHave.size)
    }

    @Test
    fun `rows that nobody expected are named`() {
        val score = score(right + listOf(row("years", PARTIAL), row("B2B", MISSING), row("Developer", HAVE)))

        assertEquals(listOf("years"), score.extra.filter { it.isRepeat }.map { it.row.vacancyQuote })
        assertEquals(listOf("B2B"), score.extra.filter { it.isForbidden }.map { it.row.vacancyQuote })
        assertEquals(3, score.extra.size)
    }

    @Test
    fun `a wrong importance is shown apart from wrong answers`() {
        val score = score(right.dropLast(1) + row("Rust", MISSING))

        assertEquals(listOf("Rust"), score.wrongImportance.map { it.expected.quote })
        assertEquals(emptyList(), score.mistakes)
    }

    @Test
    fun `a failure finds nothing and an unfinished run cannot reach the threshold`() {
        val failure = MatchResult("a", null, FailureReason.TIMEOUT, record(0.0))

        assertEquals(Accuracy(0, 3), MatchScore(set(), listOf(failure)).accuracy(Importance.MUST))
        assertFalse(MatchScore(set(), listOf(failure)).reachesThreshold())
        assertFalse(MatchScore(set(), emptyList()).reachesThreshold())
    }

    @Test
    fun `the report shows the threshold the mistakes and the limits of the spec`() {
        val rows = right.dropLast(1) + nice("Rust", HAVE)
        val text = matchReport("fake", set(), listOf(MatchResult("a", rows, null, record(0.05))))

        assertContains(text, "ПОРОГ T35: не достигнут")
        assertContains(text, "Ложных «Есть»: 1")
        assertContains(text, "a «Rust»: нужно missing, ответ have, цитата «proof»")
        assertContains(text, "95% за 45 с: да, в среднем $0.0400: НЕТ, одно $0.1200: да")
    }

    /** The report of the private set can be shown to others, the page cannot. */
    @Test
    fun `the private report has no words of the CV and the page cannot be broken by a text`() {
        val evil = "$text </script><script>alert(1)</script>"
        val set = MatchSet(MatchSet.PRIVATE, "CV", listOf(MatchTask("01", evil, null)), LocalDate.EPOCH)
        val results = listOf(MatchResult("01", right, null, record(0.01)))

        val report = matchReport("fake", set, results)
        assertContains(report, "01: must missing 1, partial 1, have 1; nice missing 1, partial 0, have 0")
        assertFalse("proof" in report || "Kotlin" in report, report)

        val template = File(System.getProperty("evals.matches"), "review.html").readText()
        val page = reviewPage(template, set, results)
        assertEquals(1, page.split("</script>").size - 1)
        assertContains(page, "\\u003c/script>")
        assertFalse("\"CARDS\"" in page)
    }

    private fun set() =
        MatchSet(
            MatchSet.INVENTED,
            "CV",
            listOf(MatchTask("a", text, MatchSample("", null, listOf(kotlin, flow, years, rust), listOf("B2B")))),
            LocalDate.EPOCH,
        )

    private fun score(rows: List<Requirement>) = MatchScore(set(), listOf(MatchResult("a", rows, null, record(0.01))))

    private fun row(quote: String, answer: MatchAnswer) = Requirement(Importance.MUST, answer, quote, proof(answer))

    private fun nice(quote: String, answer: MatchAnswer) = Requirement(Importance.NICE, answer, quote, proof(answer))

    private fun proof(answer: MatchAnswer) = "proof".takeIf { answer != MISSING }

    private fun record(costUsd: Double) =
        LlmRecord("fake", "match-1", calls = 1, inputTokens = 0, outputTokens = 0, costUsd = costUsd, durationMs = 100)
}

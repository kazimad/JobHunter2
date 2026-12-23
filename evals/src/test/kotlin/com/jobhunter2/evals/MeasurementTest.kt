package com.jobhunter2.evals

import com.jobhunter2.analysis.ChoiceFact
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.LanguageLevel
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.RateAnswer
import com.jobhunter2.analysis.RateFact
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.extraction.LlmRecord
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MeasurementTest {
    private val remote = Facts(workMode = ChoiceFact(WorkMode.REMOTE, "remote"))
    private val office = Facts(workMode = ChoiceFact(WorkMode.OFFICE, "office"))

    @Test
    fun `right answers reach the threshold even with other quotes`() {
        val score = score(task("01", remote) to done("01", Facts(workMode = ChoiceFact(WorkMode.REMOTE, "home"))))

        assertTrue(score.reachesThreshold())
        assertEquals(Accuracy(1, 1), score.accuracy(Field.WORK_MODE))
    }

    @Test
    fun `one missed stop factor fails the threshold with any accuracy`() {
        val right = (1..19).map { "%02d".format(it) }.map { task(it, remote) to done(it, remote) }
        val score = score(*right.toTypedArray(), task("20", office) to done("20", remote))

        assertEquals(95.0, score.accuracy(Field.WORK_MODE).percent)
        assertEquals(listOf("20"), score.missedStops)
        assertFalse(score.reachesThreshold())
    }

    @Test
    fun `a stop factor without a quote in the text is missed`() {
        val unverified = Facts(workMode = ChoiceFact(WorkMode.OFFICE, "office", unverified = true))

        assertEquals(listOf("01"), score(task("01", office) to done("01", unverified)).missedStops)
    }

    @Test
    fun `a false stop is counted and does not hide as a missed one`() {
        val score = score(task("01", remote) to done("01", office))

        assertEquals(listOf("01"), score.falseStops)
        assertEquals(emptyList(), score.missedStops)
    }

    @Test
    fun `clarify instead of fit is shown apart from stops`() {
        val unverified = Facts(workMode = ChoiceFact(WorkMode.REMOTE, "remote", unverified = true))
        val score = score(task("01", remote) to done("01", unverified), task("02", remote) to done("02", remote))

        assertEquals(listOf("01"), score.otherVerdicts)
        assertEquals(emptyList(), score.missedStops + score.falseStops)
        assertTrue(score.reachesThreshold())
    }

    @Test
    fun `without a verdict all fields are wrong but no stop factor is missed`() {
        val score =
            score(
                task("01", office) to RunResult("01", null, null, FailureReason.TIMEOUT, record()),
                task("02", office) to RunResult("02", ExpectedKind.NOT_A_VACANCY, null, null, record()),
            )

        assertEquals(listOf("01", "02"), score.withoutVerdict)
        assertEquals(listOf("01", "02"), score.wrongKind.map { it.id })
        assertEquals(emptyList(), score.missedStops)
        Field.entries.forEach { assertEquals(Accuracy(0, 2), score.accuracy(it)) }
    }

    @Test
    fun `an unfinished run cannot reach the threshold`() {
        val set = TaskSet(listOf(task("01", remote), task("02", remote)), criteria)

        assertFalse(Score(set, listOf(done("01", remote))).reachesThreshold())
    }

    @Test
    fun `extra values do not matter when nothing is stated`() {
        val nothing = Facts(rate = RateFact(RateAnswer.NOT_STATED))
        val zeros = Facts(rate = RateFact(RateAnswer.NOT_STATED, min = 0.0, max = 0.0))

        assertEquals(emptyList(), differentFields(nothing, zeros))
    }

    @Test
    fun `the report shows both values of a mistake`() {
        val fluent = Facts(polish = ChoiceFact(LanguageLevel.C1_PLUS, "Fluent Polish"))
        val set = TaskSet(listOf(task("11", fluent)), criteria)

        val text = report("fake", set, TaskSet(emptyList(), criteria), listOf(done("11", Facts())))

        assertContains(text, "ПОРОГ ЭТАПА 1: не достигнут")
        assertContains(text, "Пропущенные стоп-факторы: 1 (11)")
        assertContains(text, "11 polish: нужно c1_plus, ответ not_stated")
    }

    @Test
    fun `the money limit stops the run`() =
        runTest {
            val asked = mutableListOf<String>()
            val candidate =
                Candidate("fake", parallel = 1) {
                    asked += it.id
                    Extraction.Done(it.facts, record(costUsd = 1.0))
                }

            val results = measure(candidate, tasks(10), Budget(3.0)) {}

            assertEquals(3, asked.size)
            assertEquals(3, results.size)
        }

    @Test
    fun `a rejected first request stops the run`() =
        runTest {
            listOf(FailureReason.REJECTED_REQUEST, FailureReason.UNAVAILABLE).forEach { reason ->
                var calls = 0
                val candidate =
                    Candidate("fake", parallel = 1) {
                        calls++
                        Extraction.Failed(reason, record())
                    }

                assertEquals(emptyList(), measure(candidate, tasks(10), Budget(3.0)) {})
                assertEquals(1, calls)
            }
        }

    private fun tasks(count: Int) = (1..count).map { task("$it", remote) }

    private fun task(id: String, facts: Facts) = Task(id, "text $id", ExpectedKind.VACANCY, facts)

    private fun done(id: String, facts: Facts) = RunResult(id, ExpectedKind.VACANCY, facts, null, record())

    private fun score(vararg pairs: Pair<Task, RunResult>) =
        Score(TaskSet(pairs.map { it.first }, criteria), pairs.map { it.second })

    private fun record(costUsd: Double = 0.0) =
        LlmRecord("fake", "v1", calls = 1, inputTokens = 0, outputTokens = 0, costUsd = costUsd, durationMs = 100)

    private val criteria =
        Criteria(
            workModes = setOf(WorkMode.REMOTE),
            contracts = setOf(ContractType.B2B),
            polish = LanguageSkill.UP_TO_B1,
            english = LanguageSkill.C1_PLUS,
        )
}

package com.jobhunter2.evals

import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.rules.evaluate
import kotlinx.serialization.Serializable

/** What a model returned for one task. The facts hold quotes, so results of real vacancies are private. */
@Serializable
data class RunResult(
    override val id: String,
    /** Null when the analysis failed. */
    val kind: ExpectedKind?,
    /** Only for a vacancy. */
    val facts: Facts?,
    override val failure: FailureReason?,
    override val record: LlmRecord,
    /** Runs before 2026-12-25 do not have it. */
    val name: VacancyName = VacancyName(),
) : Measured

fun Extraction.toResult(id: String): RunResult =
    when (this) {
        is Extraction.Done -> RunResult(id, ExpectedKind.VACANCY, facts, null, record, VacancyName(title, company))
        is Extraction.NotAVacancy -> RunResult(id, ExpectedKind.NOT_A_VACANCY, null, null, record)
        is Extraction.UnsupportedLanguage -> RunResult(id, ExpectedKind.OTHER_LANGUAGE, null, null, record)
        is Extraction.Failed -> RunResult(id, null, null, reason, record)
        is Extraction.Rejected -> error("$id: the text has a wrong length, $error")
    }

data class Accuracy(
    val correct: Int,
    val total: Int,
) {
    val percent: Double get() = if (total == 0) 0.0 else 100.0 * correct / total
}

/** Compares results with the right answers by the rules of section 8 of the spec. */
class Score(
    set: TaskSet,
    results: List<RunResult>,
) {
    private class Pair(
        val task: Task,
        val result: RunResult,
        val expected: Verdict,
        val actual: Verdict?,
    ) {
        /** Without facts every field is wrong. */
        val wrongFields: List<Field> = result.facts?.let { differentFields(task.facts, it) } ?: Field.entries
    }

    private val resultById = results.associateBy { it.id }
    private val vacancies =
        set.tasks.filter { it.kind == ExpectedKind.VACANCY }.mapNotNull { task ->
            resultById[task.id]?.let { result ->
                Pair(
                    task,
                    result,
                    expected = evaluate(task.facts, set.criteria).verdict,
                    actual = result.facts?.let { evaluate(it, set.criteria).verdict },
                )
            }
        }

    /** False when the run stopped early. Such a run cannot prove the threshold. */
    val isComplete: Boolean = set.tasks.all { it.id in resultById }

    /** Texts with a wrong kind or without any answer. */
    val wrongKind: List<Task> = set.tasks.filter { task -> resultById[task.id]?.let { it.kind != task.kind } ?: false }

    /** The user would see "fit" or "clarify" instead of "stop": the most dangerous mistake. */
    val missedStops: List<String> =
        vacancies
            .filter { it.expected == Verdict.STOP && it.actual != null && it.actual != Verdict.STOP }
            .map { it.task.id }

    val falseStops: List<String> =
        vacancies.filter { it.expected != Verdict.STOP && it.actual == Verdict.STOP }.map { it.task.id }

    /** "Clarify" instead of "fit" or the reverse: the user gets an extra question or misses one. */
    val otherVerdicts: List<String> =
        vacancies
            .filter { it.expected != Verdict.STOP && it.actual != null && it.actual != Verdict.STOP }
            .filter { it.expected != it.actual }
            .map { it.task.id }

    val withoutVerdict: List<String> = vacancies.filter { it.actual == null }.map { it.task.id }

    /** Fields that differ, only for vacancies that have facts. */
    val mistakes: List<Difference> =
        vacancies.filter { it.actual != null }.flatMap { pair -> pair.wrongFields.map { Difference(pair.task.id, it) } }

    fun accuracy(field: Field, ids: (String) -> Boolean = { true }): Accuracy =
        vacancies.filter { ids(it.task.id) }.let { part ->
            Accuracy(correct = part.count { field !in it.wrongFields }, total = part.size)
        }

    fun reachesThreshold(): Boolean =
        isComplete && missedStops.isEmpty() && KEY_FIELDS.all { accuracy(it).percent >= MIN_PERCENT }

    companion object {
        val KEY_FIELDS = setOf(Field.WORK_MODE, Field.CONTRACT, Field.POLISH, Field.ENGLISH)
        const val MIN_PERCENT = 90.0
    }
}

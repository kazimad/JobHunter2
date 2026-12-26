package com.jobhunter2.evals

import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.analysis.Requirement
import com.jobhunter2.analysis.wireName
import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.Matching
import com.jobhunter2.extraction.QuoteFinder
import kotlinx.serialization.Serializable

/** What a model returned for one vacancy. Results of real vacancies hold quotes from the real CV, so they are private. */
@Serializable
data class MatchResult(
    override val id: String,
    /** Null when the comparison failed. */
    val requirements: List<Requirement>?,
    override val failure: FailureReason?,
    override val record: LlmRecord,
) : Measured

fun Matching.toResult(id: String): MatchResult =
    when (this) {
        is Matching.Done -> MatchResult(id, requirements, null, record)
        is Matching.Failed -> MatchResult(id, null, reason, record)
    }

/** One expected requirement and the row of the model about it. Null: the model has not found it. */
data class MatchPair(
    val id: String,
    val expected: ExpectedRequirement,
    val actual: Requirement?,
) {
    val isRight: Boolean get() = actual?.answer == expected.answer
}

/** A row with `have` about something that the CV does not have. */
data class FalseHave(
    val id: String,
    val row: Requirement,
)

/** A row that nobody expected. */
data class ExtraRow(
    val id: String,
    val row: Requirement,
    /** The model has another row about the same words. */
    val isRepeat: Boolean,
    /** A condition of the work or a personal quality (FR-6). */
    val isForbidden: Boolean,
)

/** Compares the invented set with the answers of a model by the rules of section 8 of spec 006. */
class MatchScore(
    set: MatchSet,
    results: List<MatchResult>,
) {
    private val resultById = results.associateBy { it.id }

    /** False when the run stopped early or something failed. Such a run cannot prove the threshold. */
    val isComplete: Boolean = set.tasks.all { resultById[it.id]?.requirements != null }

    val pairs: List<MatchPair>
    val extra: List<ExtraRow>

    /** The user would think that the CV has what it does not have: the most dangerous mistake. Extra rows count too. */
    val falseHave: List<FalseHave>

    init {
        val pairs = mutableListOf<MatchPair>()
        val extra = mutableListOf<ExtraRow>()
        val falseHave = mutableListOf<FalseHave>()
        for (task in set.tasks) {
            val expected = task.expected ?: continue
            // A failure finds nothing. A vacancy that was not asked about says nothing about the model.
            val rows = (resultById[task.id] ?: continue).requirements.orEmpty()
            val text = QuoteFinder(task.text)
            val found = assign(text, expected.requirements, rows)
            pairs += expected.requirements.map { MatchPair(task.id, it, found[it]) }
            val extraRows = (rows - found.values.toSet()).map { extraRow(task.id, it, text, expected) }
            extra += extraRows
            falseHave +=
                rows
                    .filter { row ->
                        val label = found.entries.find { it.value == row }?.key
                        val extraRow = extraRows.find { it.row == row }
                        row.answer == MatchAnswer.HAVE && isFalse(row, label, extraRow, text, expected)
                    }.map { FalseHave(task.id, it) }
        }
        this.pairs = pairs
        this.extra = extra
        this.falseHave = falseHave
    }

    val mistakes: List<MatchPair> = pairs.filter { !it.isRight }

    val wrongImportance: List<MatchPair> =
        pairs.filter { it.actual != null && it.actual.importance != it.expected.importance }

    /** [label] is what the row answers, or [extraRow] tells that nobody expected it. */
    private fun isFalse(
        row: Requirement,
        label: ExpectedRequirement?,
        extraRow: ExtraRow?,
        text: QuoteFinder,
        sample: MatchSample,
    ): Boolean {
        val gaps = sample.requirements.filter { it.answer != MatchAnswer.HAVE }
        val words = QuoteFinder(row.vacancyQuote)
        return label in gaps ||
            gaps.any { it.quote in words } ||
            (extraRow != null && (extraRow.isForbidden || gaps.any { closeness(text, it.quote, row.vacancyQuote) > 0 }))
    }

    private fun extraRow(id: String, row: Requirement, text: QuoteFinder, sample: MatchSample): ExtraRow {
        val words = QuoteFinder(row.vacancyQuote.lowercase())
        return ExtraRow(
            id = id,
            row = row,
            isRepeat = sample.requirements.any { closeness(text, it.quote, row.vacancyQuote) > 0 },
            isForbidden = sample.forbidden.any { it.lowercase() in words },
        )
    }

    fun accuracy(importance: Importance): Accuracy =
        pairs.filter { it.expected.importance == importance }.let { part ->
            Accuracy(part.count { it.isRight }, part.size)
        }

    fun reachesThreshold(): Boolean =
        isComplete &&
            falseHave.isEmpty() &&
            extra.none { it.isForbidden } &&
            accuracy(Importance.MUST).percent >= MIN_PERCENT

    companion object {
        const val MIN_PERCENT = 90.0
    }
}

/**
 * Gives every row to at most one expected requirement, the closest quotes first.
 * "Kotlin, Flow" as one row is only one of the two requirements.
 */
private fun assign(
    text: QuoteFinder,
    expected: List<ExpectedRequirement>,
    rows: List<Requirement>,
): Map<ExpectedRequirement, Requirement> {
    val found = mutableMapOf<ExpectedRequirement, Requirement>()
    expected
        .flatMap { label -> rows.map { row -> Triple(label, row, closeness(text, label.quote, row.vacancyQuote)) } }
        .filter { (_, _, closeness) -> closeness > 0 }
        .sortedByDescending { (_, _, closeness) -> closeness }
        .forEach { (label, row) -> if (label !in found && row !in found.values) found[label] = row }
    return found
}

/** From 0, no common words, to 1, the same place. A quote can have several places, the closest two count. */
private fun closeness(text: QuoteFinder, first: String, second: String): Double =
    text
        .places(first)
        .flatMap { a ->
            text.places(second).map { b ->
                val common = minOf(a.last, b.last) - maxOf(a.first, b.first) + 1
                if (common <= 0) 0.0 else common.toDouble() / (maxOf(a.last, b.last) - minOf(a.first, b.first) + 1)
            }
        }.maxOrNull() ?: 0.0

fun matchReport(model: String, set: MatchSet, results: List<MatchResult>): String =
    buildString {
        appendLine(
            "=== $model, сравнение с CV, набор ${set.name}, промпт ${results.firstOrNull()?.record?.promptVersion} ===",
        )
        appendLine("Вакансий: ${results.size} из ${set.tasks.size}")
        appendLine()
        if (set.tasks.all { it.expected != null }) {
            appendScore(MatchScore(set, results))
        } else {
            appendCounts(results)
        }
        appendLine()
        val unverified = results.sumOf { result -> result.requirements.orEmpty().count { it.unverified } }
        append(operations(results, "одно сравнение", MAX_SECONDS, "ответов без цитаты в CV: $unverified"))
        appendLimits(results)
    }

private fun StringBuilder.appendScore(score: MatchScore) {
    appendLine(
        when {
            !score.isComplete -> "ПОРОГ T35: не проверен, есть вакансии без ответа"
            score.reachesThreshold() -> "ПОРОГ T35: достигнут"
            else -> "ПОРОГ T35: не достигнут"
        },
    )
    appendLine("Ложных «Есть»: ${score.falseHave.size}, допустимо 0")
    for ((id, row) in score.falseHave) appendLine("    $id «${row.vacancyQuote}», цитата «${row.cvQuote.orEmpty()}»")
    appendLine("Условий работы и личных качеств в списке: ${score.extra.count { it.isForbidden }}, допустимо 0")
    appendLine(
        "Верных обязательных: ${score.accuracy(
            Importance.MUST,
        ).toText()}, нужно не меньше ${MatchScore.MIN_PERCENT.toInt()}%",
    )
    appendLine("Верных желательных: ${score.accuracy(Importance.NICE).toText()}")
    appendLine("Ошибки: ${score.mistakes.size}")
    for ((id, expected, actual) in score.mistakes) {
        val answer = actual?.run { "${this.answer.wireName}, цитата «${cvQuote.orEmpty()}»" } ?: "не найдено"
        appendLine("    $id «${expected.quote}»: нужно ${expected.answer.wireName}, ответ $answer")
    }
    appendLine(
        "Обязательное спутано с желательным: ${score.wrongImportance.map {
            "${it.id} «${it.expected.quote}»"
        }.withCount()}",
    )
    appendLine("Лишних строк: ${score.extra.size}")
    for ((id, row, isRepeat, isForbidden) in score.extra) {
        val kind =
            when {
                isForbidden -> "ЭТО НЕ ТРЕБОВАНИЕ"
                isRepeat -> "повтор"
                else -> "проверь глазами"
            }
        appendLine("    $id «${row.vacancyQuote}»: ${row.answer.wireName}, $kind")
    }
}

/** Without the words of the CV and of the vacancies: this text can be shown to others. */
private fun StringBuilder.appendCounts(results: List<MatchResult>) {
    for (result in results) {
        val rows = result.requirements
        if (rows == null) {
            appendLine("${result.id}: сбой ${result.failure?.wireName}")
            continue
        }
        val counts =
            Importance.entries.joinToString("; ") { importance ->
                val part = rows.filter { it.importance == importance }
                "${importance.wireName} " +
                    MatchAnswer.entries.joinToString(
                        ", ",
                    ) { answer -> "${answer.wireName} ${part.count { it.answer == answer }}" }
            }
        appendLine("${result.id}: $counts")
    }
}

private fun StringBuilder.appendLimits(results: List<MatchResult>) {
    if (results.isEmpty()) return
    val costs = results.map { it.record.costUsd }
    val slow = results.map { it.record.durationMs / 1000.0 }.sorted().percentile(95)

    fun mark(isFine: Boolean) = if (isFine) "да" else "НЕТ"
    appendLine(
        "В пределах спеки: 95% за $MAX_SECONDS с: ${mark(
            slow <= MAX_SECONDS,
        )}, в среднем ${usd(MAX_AVERAGE_USD)}: ${mark(
            costs.average() <= MAX_AVERAGE_USD,
        )}, одно ${usd(MAX_ONE_USD)}: ${mark(costs.max() <= MAX_ONE_USD)}",
    )
}

/** NFR-1 and NFR-2 of spec 006. */
internal const val MAX_SECONDS = 45
internal const val MAX_AVERAGE_USD = 0.04
internal const val MAX_ONE_USD = 0.12

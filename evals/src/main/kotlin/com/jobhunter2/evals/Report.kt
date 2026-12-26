package com.jobhunter2.evals

import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.wireName
import java.util.Locale
import kotlin.math.ceil

/** The prompt may be tuned only on these vacancies, so the others are shown apart. */
private val TUNING_IDS = (1..10).map { "%02d".format(it) }.toSet()

fun report(model: String, reference: TaskSet, synthetic: TaskSet, results: List<RunResult>): String =
    buildString {
        val main = Score(reference, results)
        val extra = Score(synthetic, results)
        val version = results.firstOrNull()?.record?.promptVersion

        appendLine("=== $model, промпт $version ===")
        appendLine()
        val done = results.count { it.id in reference.tasks.map(Task::id) }
        when {
            !main.isComplete -> appendLine("ПОРОГ ЭТАПА 1: не проверен, разобрано $done из ${reference.tasks.size}")
            main.reachesThreshold() -> appendLine("ПОРОГ ЭТАПА 1: достигнут")
            else -> appendLine("ПОРОГ ЭТАПА 1: не достигнут")
        }
        appendLine("Пропущенные стоп-факторы: ${main.missedStops.withCount()}")
        appendLine("Ложные стопы: ${main.falseStops.withCount()}")
        appendLine("Путаница fit и clarify: ${main.otherVerdicts.withCount()}")
        appendLine("Без вердикта: ${main.withoutVerdict.withCount()}")
        appendLine()
        appendLine("%-15s %14s %14s %14s".format("Верные ответы", "все", "01-10", "11-30"))
        Field.entries.forEach { field ->
            val mark = if (field in Score.KEY_FIELDS) "*" else " "
            val columns =
                listOf(
                    main.accuracy(field),
                    main.accuracy(field) { it in TUNING_IDS },
                    main.accuracy(field) { it !in TUNING_IDS },
                ).joinToString(" ") { "%14s".format(it.toText()) }
            appendLine("%-15s %s".format("$mark ${field.wireName}", columns))
        }
        appendLine("* поле входит в порог, нужно не меньше ${Score.MIN_PERCENT.toInt()}%")
        appendMistakes("Ошибки на вакансиях", main, reference, results)
        appendLine()
        append(namesReport(reference, results))

        appendLine()
        appendLine("Придуманные тексты: ${synthetic.tasks.count { task -> results.any { it.id == task.id } }}")
        appendLine("  неверный тип текста: ${extra.wrongKind.map { it.id }.withCount()}")
        appendLine("  пропущенные стоп-факторы: ${extra.missedStops.withCount()}")
        appendLine("  ложные стопы: ${extra.falseStops.withCount()}")
        appendLine("  путаница fit и clarify: ${extra.otherVerdicts.withCount()}")
        appendMistakes("  Ошибки в полях", extra, synthetic, results)
        append(namesReport(synthetic, results).prependIndent("  "))

        appendLine()
        append(operations(results))
    }

private fun StringBuilder.appendMistakes(title: String, score: Score, set: TaskSet, results: List<RunResult>) {
    appendLine("$title: ${score.mistakes.size}")
    score.mistakes.forEach { (id, field) ->
        val expected = set.tasks.first { it.id == id }.facts
        val actual = checkNotNull(results.first { it.id == id }.facts)
        appendLine("    $id ${field.wireName}: нужно ${expected.show(field)}, ответ ${actual.show(field)}")
    }
}

internal fun Facts.show(field: Field): String =
    answer(field)
        .values
        .joinToString(" ")
        .replace("\"", "")
        .ifEmpty { "not_stated" }

internal fun operations(results: List<RunResult>): String {
    val unverified = results.sumOf { result -> Field.entries.count { result.facts?.get(it)?.unverified == true } }
    return operations(results, "один разбор", slowSeconds = 30, "фактов без цитаты в тексте: $unverified")
}

/** [one] names one work, and more than [slowSeconds] is too long for it. */
internal fun operations(results: List<Measured>, one: String, slowSeconds: Int, unverified: String): String =
    buildString {
        val records = results.map { it.record }
        if (records.isEmpty()) return@buildString
        val seconds = records.map { it.durationMs / 1000.0 }.sorted()
        val costs = records.map { it.costUsd }
        val failures = results.mapNotNull { it.failure }.groupingBy { it.wireName }.eachCount()

        appendLine(
            "Цена: всего %s, %s %s, самый дорогой %s"
                .format(usd(costs.sum()), one, usd(costs.average()), usd(costs.max())),
        )
        appendLine(
            "Время: обычно %.1f с, 95%% не дольше %.1f с, максимум %.1f с. Дольше $slowSeconds с: %d"
                .format(
                    Locale.ROOT,
                    seconds.percentile(50),
                    seconds.percentile(95),
                    seconds.last(),
                    seconds.count { it > slowSeconds },
                ),
        )
        appendLine("Повторных вызовов: ${records.sumOf { it.calls - 1 }}, $unverified")
        appendLine("Сбои: ${failures.entries.joinToString { "${it.key} ${it.value}" }.ifEmpty { "нет" }}")
    }

internal fun List<String>.withCount(): String = if (isEmpty()) "0" else "$size (${joinToString()})"

internal fun Accuracy.toText(): String = "$correct/$total %3.0f%%".format(Locale.ROOT, percent)

internal fun usd(amount: Double): String = "$%.4f".format(Locale.ROOT, amount)

/** The nearest-rank method on a sorted list. */
internal fun List<Double>.percentile(percent: Int): Double = this[ceil(size * percent / 100.0).toInt() - 1]

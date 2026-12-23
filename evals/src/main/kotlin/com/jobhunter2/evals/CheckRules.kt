package com.jobhunter2.evals

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Field
import java.io.File

/**
 * Compares the rules with the owner's answers, without an LLM (T6). Run: `./gradlew :evals:run`.
 * Also shows where the two labellings differ, and where the owner corrected them.
 */
fun main() {
    val folder = File("private")
    val criteria = json.decodeFromString<Criteria>(File(folder, "criteria.json").readText())
    val all = json.decodeFromString<Map<String, Label>>(File(folder, "labels.json").readText())
    val labels = all.filterValues { it.checked }

    println("В эталоне: ${labels.size} из ${all.size}")
    if (labels.isEmpty()) return
    printRules(checkRules(labels, criteria))

    val first = readLabels(folder, "draft")
    val second = readLabels(folder, "second")
    println()
    printDifferences("Две разметки расходятся", first, second)
    printDifferences("Эталон расходится с первой", labels, first)
    printDifferences("Эталон расходится со второй", labels, second)
}

private fun printRules(checks: List<RuleCheck>) {
    println(
        "\nПравила: " +
            checks
                .groupingBy { it.analysis.verdict }
                .eachCount()
                .entries
                .joinToString { "${it.key} ${it.value}" },
    )
    println(
        "Совпало с автором: ${checks.count {
            it.agrees == true
        }}, расходится: ${checks.count { it.agrees == false }}, " +
            "нет ясного ответа: ${checks.count { it.agrees == null }}",
    )
    checks.forEach { check ->
        val mark =
            when (check.agrees) {
                true -> "совпало"
                false -> "РАСХОДИТСЯ"
                null -> "нет ответа"
            }
        val reasons = check.analysis.stopFactors.joinToString { "${it.field} (нужно: ${it.criterion.joinToString()})" }
        val questions =
            check.analysis.questions
                .joinToString()
                .ifEmpty { "нет" }
        println("  ${check.id} $mark: автор ${check.owner ?: "-"}, правила ${check.analysis.verdict}")
        if (reasons.isNotEmpty()) println("      стоп: $reasons")
        println("      вопросы: $questions")
    }
}

private fun printDifferences(title: String, first: Map<String, Label>, second: Map<String, Label>) {
    val differences = compareAnswers(first, second)
    val places = differences.joinToString { "${it.id} ${it.field}" }.ifEmpty { "нет" }
    println("$title: ${differences.size} из ${first.size * Field.entries.size} полей. $places")
}

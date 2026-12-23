package com.jobhunter2.evals

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Field
import java.io.File

/**
 * Compares the rules with the owner's answers, without an LLM (T6).
 * Run: `./gradlew :evals:run`. `--args=--drafts` also takes unchecked drafts: only to test the tool, not as a result.
 */
fun main(args: Array<String>) {
    val folder = File("private")
    val criteria = json.decodeFromString<Criteria>(File(folder, "criteria.json").readText())
    val all = json.decodeFromString<Map<String, Label>>(File(folder, "labels.json").readText())
    val drafts =
        folder
            .listFiles { file -> file.name.matches(Regex("draft-.*\\.json")) }
            .orEmpty()
            .map { json.decodeFromString<Map<String, Label>>(it.readText()) }
            .fold(emptyMap<String, Label>()) { sum, part -> sum + part }
    val labels =
        if ("--drafts" in
            args
        ) {
            all.mapValues { (id, l) -> if (l.checked) l else l.copy(fields = drafts.getValue(id).fields) }
        } else {
            all.filterValues { it.checked }
        }

    println("Проверено автором: ${all.values.count { it.checked }} из ${all.size}")
    if (labels.isEmpty()) return
    printRules(checkRules(labels, criteria))
    printDrafts("Без черновика", labels.filterValues { it.checked && it.blind }, drafts)
    printDrafts("С черновиком", labels.filterValues { it.checked && !it.blind }, drafts)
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

private fun printDrafts(title: String, labels: Map<String, Label>, drafts: Map<String, Label>) {
    if (labels.isEmpty()) return
    val differences = compareWithDraft(labels, drafts)
    val total = labels.size * Field.entries.size
    println("\n$title: автор ответил иначе в ${differences.size} из $total полей (${differences.size * 100 / total}%)")
    differences.groupBy { it.id }.forEach { (id, fields) -> println("  $id: ${fields.joinToString { it.field.name }}") }
}

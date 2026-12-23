package com.jobhunter2.evals

import com.jobhunter2.analysis.Analysis
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.analysis.evaluate
import com.jobhunter2.analysis.wireName
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject

data class RuleCheck(
    val id: String,
    val owner: OwnerVerdict?,
    val analysis: Analysis,
) {
    /** Null when the owner gave no clear answer. */
    val agrees: Boolean? =
        when (owner) {
            OwnerVerdict.FIT -> analysis.verdict != Verdict.STOP
            OwnerVerdict.STOP -> analysis.verdict == Verdict.STOP
            OwnerVerdict.UNSURE, null -> null
        }
}

fun checkRules(labels: Map<String, Label>, criteria: Criteria): List<RuleCheck> =
    labels.map { (id, label) -> RuleCheck(id, label.verdict, evaluate(label.facts(), criteria)) }

data class Difference(
    val id: String,
    val field: Field,
)

/** Places where two labellings of the same vacancies differ. */
fun compareAnswers(first: Map<String, Label>, second: Map<String, Label>): List<Difference> =
    first.flatMap { (id, label) ->
        differentFields(label.facts(), second.getValue(id).facts()).map { Difference(id, it) }
    }

/** Quotes are not compared: different ones can prove the same fact. */
fun differentFields(first: Facts, second: Facts): List<Field> =
    Field.entries.filter { first.answer(it) != second.answer(it) }

private val NOT_COMPARED = setOf("quote", "unverified")

/**
 * The fact written back to JSON: `20` and `20.0`, or a missing and an empty value, become equal.
 * Lists become sets, because the order of contract types means nothing.
 * When nothing is stated, the extra values mean nothing too.
 */
internal fun Facts.answer(field: Field): Map<String, Any> {
    if (!this[field].isStated) return emptyMap()
    val fact =
        json
            .encodeToJsonElement(Facts.serializer(), this)
            .jsonObject
            .getValue(field.wireName)
            .jsonObject
    return (fact - NOT_COMPARED).mapValues { (_, value) -> if (value is JsonArray) value.toSet() else value }
}

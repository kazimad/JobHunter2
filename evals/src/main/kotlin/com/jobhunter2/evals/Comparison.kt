package com.jobhunter2.evals

import com.jobhunter2.analysis.Analysis
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.analysis.evaluate
import kotlinx.serialization.json.JsonElement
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

data class DraftDifference(
    val id: String,
    val field: Field,
)

/** Fields where the owner's answer differs from the draft. Quotes are not compared: different ones can prove the same fact. */
fun compareWithDraft(labels: Map<String, Label>, drafts: Map<String, Label>): List<DraftDifference> =
    labels.flatMap { (id, label) ->
        val draft = drafts.getValue(id)
        Field.entries
            .filter { label.answer(it) != draft.answer(it) }
            .map { DraftDifference(id, it) }
    }

private val NOT_COMPARED = setOf("quote", "unverified")

/** The decoded fact written back to JSON: `20` and `20.0`, or a missing and an empty value, become equal. */
private fun Label.answer(field: Field): Map<String, JsonElement> {
    val facts = json.encodeToJsonElement(Facts.serializer(), facts()).jsonObject
    val name = Field.serializer().descriptor.getElementName(field.ordinal)
    return facts[name]?.jsonObject.orEmpty() - NOT_COMPARED
}

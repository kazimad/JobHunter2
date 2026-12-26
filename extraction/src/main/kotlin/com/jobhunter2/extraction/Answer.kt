package com.jobhunter2.extraction

import com.jobhunter2.analysis.Answer
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.Exclusivity
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.LanguageLevel
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.RateAnswer
import com.jobhunter2.analysis.Region
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.analysis.Workload
import com.jobhunter2.analysis.wireName
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

/** What the LLM returns: [ANSWER_SCHEMA] describes exactly this class. */
@Serializable
internal data class LlmAnswer(
    val kind: TextKind,
    /** Empty when the text does not name it, like a quote. The same for [company]. */
    val title: String,
    val company: String,
    val facts: Facts,
)

@Serializable
internal enum class TextKind {
    @SerialName("vacancy")
    VACANCY,

    @SerialName("other_language")
    OTHER_LANGUAGE,

    @SerialName("not_a_vacancy")
    NOT_A_VACANCY,
}

/** Claude 5.5 and earlier can change the case of a schema value, so the case is ignored. */
@OptIn(ExperimentalSerializationApi::class)
private val answerJson = Json { decodeEnumsCaseInsensitive = true }

/** Returns null when the answer breaks the schema. */
internal fun parseAnswer(json: String): LlmAnswer? =
    try {
        val root = answerJson.parseToJsonElement(json).jsonObject
        // `Facts` has a default for every field, so a missing one would silently become `not_stated`.
        val hasAllFacts =
            root["facts"]
                ?.jsonObject
                ?.keys
                .orEmpty()
                .containsAll(Field.entries.map { it.wireName })
        if (hasAllFacts) answerJson.decodeFromJsonElement<LlmAnswer>(root) else null
    } catch (_: IllegalArgumentException) {
        // Covers broken JSON, unknown values and impossible facts, such as `not_stated` next to `b2b`.
        null
    }

/**
 * Names and values come from the Kotlin types, so the schema cannot drift from the rules.
 * The quote goes before the value: the model finds the evidence first and then decides.
 */
internal val ANSWER_SCHEMA: JsonObject =
    objectSchema(
        "kind" to enumSchema<TextKind>(),
        "title" to STRING,
        "company" to STRING,
        "facts" to objectSchema(*Field.entries.map { it.wireName to factSchema(it) }.toTypedArray()),
    )

private fun factSchema(field: Field): JsonObject =
    when (field) {
        Field.WORK_MODE -> {
            choiceSchema<WorkMode>()
        }

        Field.REGION -> {
            choiceSchema<Region>()
        }

        Field.CONTRACT -> {
            objectSchema("quote" to STRING, "value" to listSchema(enumSchema<ContractType>(), minItems = 1))
        }

        Field.POLISH, Field.ENGLISH -> {
            choiceSchema<LanguageLevel>()
        }

        Field.WORKLOAD -> {
            choiceSchema<Workload>("hours_min" to NUMBER_OR_NULL, "hours_max" to NUMBER_OR_NULL)
        }

        Field.RATE -> {
            choiceSchema<RateAnswer>(
                "min" to NUMBER_OR_NULL,
                "max" to NUMBER_OR_NULL,
                "currency" to orNull(enumSchema<Currency>()),
                "period" to orNull(enumSchema<Period>()),
            )
        }

        Field.EXCLUSIVITY -> {
            choiceSchema<Exclusivity>()
        }
    }

private inline fun <reified T> choiceSchema(
    vararg extras: Pair<String, JsonObject>,
): JsonObject
    where T : Enum<T>, T : Answer = objectSchema("quote" to STRING, "value" to enumSchema<T>(), *extras)

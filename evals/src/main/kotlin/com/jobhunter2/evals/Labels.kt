package com.jobhunter2.evals

import com.jobhunter2.analysis.Facts
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File

internal val json = Json { ignoreUnknownKeys = true }

/** One vacancy in `private/labels.json` or `private/draft-*.json` and `private/second-*.json`. Unfinished answers are null, so [fields] stay raw. */
@Serializable
data class Label(
    val fields: JsonObject,
    val verdict: OwnerVerdict? = null,
    val checked: Boolean = false,
) {
    fun facts(): Facts = json.decodeFromJsonElement(fields)
}

/** The owner's answer to "Would you apply?". */
@Serializable
enum class OwnerVerdict {
    @SerialName("fit")
    FIT,

    @SerialName("stop")
    STOP,

    @SerialName("unsure")
    UNSURE,
}

/** One of the two labellings, `draft` or `second`. */
fun readLabels(folder: File, name: String): Map<String, Label> =
    folder
        .listFiles { file -> file.name.matches(Regex("$name-.*\\.json")) }
        .orEmpty()
        .map { json.decodeFromString<Map<String, Label>>(it.readText()) }
        .fold(emptyMap()) { sum, part -> sum + part }

fun readAnswers(folder: File, name: String): Map<String, Facts> =
    readLabels(folder, name).mapValues {
        it.value.facts()
    }

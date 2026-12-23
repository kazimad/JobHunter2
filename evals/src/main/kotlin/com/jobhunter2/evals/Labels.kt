package com.jobhunter2.evals

import com.jobhunter2.analysis.Facts
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

internal val json = Json { ignoreUnknownKeys = true }

/** One vacancy in `private/labels.json` or `private/draft-*.json`. Unfinished answers are null, so [fields] stay raw. */
@Serializable
data class Label(
    val fields: JsonObject,
    val verdict: OwnerVerdict? = null,
    val checked: Boolean = false,
    val blind: Boolean = false,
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

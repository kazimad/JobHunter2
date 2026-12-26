package com.jobhunter2.extraction

import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.TextError
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What [FactExtractor] returns. Only [Done] has facts, so nothing else can get a verdict. */
sealed interface Extraction {
    /** The text did not pass the length check. The LLM was not called. */
    data class Rejected(
        val error: TextError,
    ) : Extraction

    /** Facts without a quote in the text are marked `unverified`. */
    data class Done(
        val facts: Facts,
        val record: LlmRecord,
        /** Null when the text does not have it word for word (spec 003, FR-1). The same for [company]. */
        val title: String? = null,
        val company: String? = null,
    ) : Extraction

    data class NotAVacancy(
        val record: LlmRecord,
    ) : Extraction

    data class UnsupportedLanguage(
        val record: LlmRecord,
    ) : Extraction

    data class Failed(
        val reason: FailureReason,
        val record: LlmRecord,
    ) : Extraction

    /** Null when the LLM was not called. */
    fun recordOrNull(): LlmRecord? =
        when (this) {
            is Rejected -> null
            is Done -> record
            is NotAVacancy -> record
            is UnsupportedLanguage -> record
            is Failed -> record
        }
}

/** What one analysis cost (FR-16). It never holds the vacancy text or any part of it. */
@Serializable
data class LlmRecord(
    val model: String,
    @SerialName("prompt_version") val promptVersion: String,
    val calls: Int,
    /** Tokens of a call that timed out are unknown and not counted. */
    @SerialName("input_tokens") val inputTokens: Long,
    @SerialName("output_tokens") val outputTokens: Long,
    @SerialName("cost_usd") val costUsd: Double,
    @SerialName("duration_ms") val durationMs: Long,
    /** The last problem. It can be set for a finished analysis too, when only the second call failed. */
    val error: FailureReason? = null,
)

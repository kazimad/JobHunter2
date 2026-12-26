package com.jobhunter2.analysis

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How many requirements one comparison may have (spec 006, FR-7). */
const val MAX_REQUIREMENTS = 30

/** One thing that a vacancy expects from the candidate, and what the CV says about it (spec 006). */
@Serializable
data class Requirement(
    val importance: Importance,
    val answer: MatchAnswer,
    /** The words of the vacancy, checked by code. */
    @SerialName("vacancy_quote") val vacancyQuote: String,
    /**
     * The words of the CV, checked by code. Null for [MatchAnswer.MISSING].
     * Null for another answer means that a newer CV does not have these words any more (FR-19).
     */
    @SerialName("cv_quote") val cvQuote: String? = null,
    /** The sentence or the line of the vacancy around [vacancyQuote]. Null when it says nothing more than the quote (FR-31). */
    @SerialName("vacancy_phrase") val vacancyPhrase: String? = null,
    /** The LLM found the skill, but its quote is not in the CV. The answer is [MatchAnswer.MISSING] then (FR-13). */
    val unverified: Boolean = false,
)

@Serializable
enum class Importance {
    @SerialName("must")
    MUST,

    @SerialName("nice")
    NICE,
}

/** In the order of the screen: the gaps come first (FR-30). */
@Serializable
enum class MatchAnswer {
    @SerialName("missing")
    MISSING,

    /** The same skill with fewer years or a lower level, or another tool for the same work. */
    @SerialName("partial")
    PARTIAL,

    @SerialName("have")
    HAVE,
}

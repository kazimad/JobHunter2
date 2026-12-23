package com.jobhunter2.analysis

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Analysis(
    val verdict: Verdict,
    @SerialName("stop_factors") val stopFactors: List<StopFactor>,
    val questions: List<Field>,
)

@Serializable
enum class Verdict {
    /** At least one fact breaks a criterion. */
    @SerialName("stop")
    STOP,

    /** Nothing is broken, but the text says something that cannot be checked. */
    @SerialName("clarify")
    CLARIFY,

    @SerialName("fit")
    FIT,
}

/** The fact and its quote are in [Facts] under the same [field]. */
@Serializable
data class StopFactor(
    val field: Field,
    val criterion: List<String>,
)

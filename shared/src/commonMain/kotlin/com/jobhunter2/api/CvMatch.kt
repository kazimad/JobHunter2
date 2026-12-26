package com.jobhunter2.api

import com.jobhunter2.analysis.Requirement
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** The comparison of one vacancy with the CV (spec 006, section 6). */
@Serializable
data class CvMatch(
    val status: MatchStatus,
    /** Only for [MatchStatus.NOT_STARTED]. Null there means a reason that this version does not know. */
    val reason: NoMatchReason? = null,
    /** Only for [NoMatchReason.LIMIT_REACHED]: when the money of the next day begins (spec 005, FR-26). */
    @SerialName("limit_opens_at") val limitOpensAt: Instant? = null,
    /** The CV has changed after [requirements] were found. */
    val outdated: Boolean = false,
    @SerialName("matched_at") val matchedAt: Instant? = null,
    /** In the order of the screen. For [MatchStatus.PROCESSING] and [MatchStatus.FAILED] it is the previous list, if there is one. */
    val requirements: List<Requirement>? = null,
)

@Serializable
enum class MatchStatus {
    @SerialName("not_started")
    NOT_STARTED,

    @SerialName("processing")
    PROCESSING,

    @SerialName("done")
    DONE,

    @SerialName("failed")
    FAILED,
}

@Serializable
enum class NoMatchReason {
    @SerialName("no_cv")
    NO_CV,

    @SerialName("stop_factor")
    STOP_FACTOR,

    @SerialName("no_criteria")
    NO_CRITERIA,

    /** The money for today was spent when the comparison had to begin. */
    @SerialName("limit_reached")
    LIMIT_REACHED,

    @SerialName("not_requested")
    NOT_REQUESTED,
}

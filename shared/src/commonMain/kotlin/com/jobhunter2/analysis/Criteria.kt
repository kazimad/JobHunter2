package com.jobhunter2.analysis

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What the user accepts. A nullable criterion that is not set is neither checked nor asked about. */
@Serializable
data class Criteria(
    @SerialName("work_modes") val workModes: Set<WorkMode>,
    val contracts: Set<ContractType>,
    val polish: LanguageSkill,
    val english: LanguageSkill,
    @SerialName("max_hours_per_week") val maxHoursPerWeek: Double? = null,
    @SerialName("min_rate") val minRate: MinRate? = null,
    @SerialName("needs_parallel_work") val needsParallelWork: Boolean = false,
)

/** What [Criteria.maxHoursPerWeek] can be (spec 004, FR-1). The server checks it, the app may use it for a hint in a form. */
val HOURS_PER_WEEK = 1.0..80.0

/** The level the user has, from the lowest to the highest. */
@Serializable
enum class LanguageSkill {
    @SerialName("none")
    NONE,

    @SerialName("up_to_b1")
    UP_TO_B1,

    @SerialName("b2")
    B2,

    @SerialName("c1_plus")
    C1_PLUS,
}

/** The lowest acceptable rate for B2B. */
@Serializable
data class MinRate(
    val amount: Double,
    val currency: Currency,
    val period: Period,
) {
    init {
        require(currency != Currency.OTHER) { "the minimum rate needs a currency with a known exchange rate" }
    }
}

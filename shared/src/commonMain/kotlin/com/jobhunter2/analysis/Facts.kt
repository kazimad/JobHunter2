package com.jobhunter2.analysis

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Facts taken from a vacancy text. Names and values follow `evals/fields.json`: a test in `:evals` compares them.
 */
@Serializable
data class Facts(
    @SerialName("work_mode") val workMode: ChoiceFact<WorkMode> = ChoiceFact(WorkMode.NOT_STATED),
    val region: ChoiceFact<Region> = ChoiceFact(Region.NOT_STATED),
    val contract: ContractFact = ContractFact(setOf(ContractType.NOT_STATED)),
    val polish: ChoiceFact<LanguageLevel> = ChoiceFact(LanguageLevel.NOT_STATED),
    val english: ChoiceFact<LanguageLevel> = ChoiceFact(LanguageLevel.NOT_STATED),
    val workload: WorkloadFact = WorkloadFact(Workload.NOT_STATED),
    val rate: RateFact = RateFact(RateAnswer.NOT_STATED),
    val exclusivity: ChoiceFact<Exclusivity> = ChoiceFact(Exclusivity.NOT_STATED),
) {
    operator fun get(field: Field): Fact =
        when (field) {
            Field.WORK_MODE -> workMode
            Field.REGION -> region
            Field.CONTRACT -> contract
            Field.POLISH -> polish
            Field.ENGLISH -> english
            Field.WORKLOAD -> workload
            Field.RATE -> rate
            Field.EXCLUSIVITY -> exclusivity
        }
}

/** The order is also the order of questions in the answer (FR-8). */
@Serializable
enum class Field {
    @SerialName("work_mode")
    WORK_MODE,

    @SerialName("region")
    REGION,

    @SerialName("contract")
    CONTRACT,

    @SerialName("polish")
    POLISH,

    @SerialName("english")
    ENGLISH,

    @SerialName("workload")
    WORKLOAD,

    @SerialName("rate")
    RATE,

    @SerialName("exclusivity")
    EXCLUSIVITY,
}

sealed interface Fact {
    val quote: String

    /** The quote was not found in the text (FR-4). */
    val unverified: Boolean
    val isStated: Boolean

    /** Only a fact with a confirmed quote can become a stop factor. */
    val isConfirmed: Boolean get() = isStated && !unverified && quote.isNotBlank()
}

/** An option of a field. `not_stated` is a normal answer, not an error. */
interface Answer {
    val isStated: Boolean
}

@Serializable
data class ChoiceFact<T : Answer>(
    val value: T,
    override val quote: String = "",
    override val unverified: Boolean = false,
) : Fact {
    override val isStated: Boolean get() = value.isStated
}

@Serializable
data class ContractFact(
    val value: Set<ContractType>,
    override val quote: String = "",
    override val unverified: Boolean = false,
) : Fact {
    init {
        require(value.isNotEmpty()) { "contract needs at least one value" }
        require(
            value.size == 1 || ContractType.NOT_STATED !in value,
        ) { "not_stated cannot be combined with other values" }
    }

    override val isStated: Boolean get() = ContractType.NOT_STATED !in value
}

@Serializable
data class WorkloadFact(
    val value: Workload,
    @SerialName("hours_min") val hoursMin: Double? = null,
    @SerialName("hours_max") val hoursMax: Double? = null,
    override val quote: String = "",
    override val unverified: Boolean = false,
) : Fact {
    override val isStated: Boolean get() = value.isStated
}

@Serializable
data class RateFact(
    val value: RateAnswer,
    val min: Double? = null,
    val max: Double? = null,
    val currency: Currency? = null,
    val period: Period? = null,
    override val quote: String = "",
    override val unverified: Boolean = false,
) : Fact {
    override val isStated: Boolean get() = value.isStated
}

@Serializable
enum class WorkMode : Answer {
    @SerialName("remote")
    REMOTE,

    @SerialName("remote_with_visits")
    REMOTE_WITH_VISITS,

    @SerialName("hybrid")
    HYBRID,

    @SerialName("office")
    OFFICE,

    @SerialName("not_stated")
    NOT_STATED,

    ;

    override val isStated: Boolean get() = this != NOT_STATED
}

@Serializable
enum class Region : Answer {
    @SerialName("worldwide")
    WORLDWIDE,

    @SerialName("europe")
    EUROPE,

    @SerialName("poland")
    POLAND,

    @SerialName("other_only")
    OTHER_ONLY,

    @SerialName("not_stated")
    NOT_STATED,

    ;

    override val isStated: Boolean get() = this != NOT_STATED
}

@Serializable
enum class ContractType : Answer {
    @SerialName("b2b")
    B2B,

    @SerialName("employment")
    EMPLOYMENT,

    @SerialName("other")
    OTHER,

    @SerialName("not_stated")
    NOT_STATED,

    ;

    override val isStated: Boolean get() = this != NOT_STATED
}

/** The level a vacancy asks for. */
@Serializable
enum class LanguageLevel : Answer {
    @SerialName("c1_plus")
    C1_PLUS,

    @SerialName("b2")
    B2,

    @SerialName("up_to_b1")
    UP_TO_B1,

    @SerialName("required_no_level")
    REQUIRED_NO_LEVEL,

    @SerialName("nice_to_have")
    NICE_TO_HAVE,

    @SerialName("not_stated")
    NOT_STATED,

    ;

    override val isStated: Boolean get() = this != NOT_STATED
}

@Serializable
enum class Workload : Answer {
    @SerialName("full_time")
    FULL_TIME,

    @SerialName("part_time")
    PART_TIME,

    @SerialName("either")
    EITHER,

    @SerialName("not_stated")
    NOT_STATED,

    ;

    override val isStated: Boolean get() = this != NOT_STATED
}

@Serializable
enum class RateAnswer : Answer {
    @SerialName("stated")
    STATED,

    @SerialName("not_stated")
    NOT_STATED,

    ;

    override val isStated: Boolean get() = this != NOT_STATED
}

@Serializable
enum class Exclusivity : Answer {
    @SerialName("restricted")
    RESTRICTED,

    @SerialName("allowed")
    ALLOWED,

    @SerialName("not_stated")
    NOT_STATED,

    ;

    override val isStated: Boolean get() = this != NOT_STATED
}

@Serializable
enum class Currency {
    PLN,
    EUR,
    USD,
    GBP,

    @SerialName("other")
    OTHER,
}

@Serializable
enum class Period {
    @SerialName("hour")
    HOUR,

    @SerialName("day")
    DAY,

    @SerialName("month")
    MONTH,

    @SerialName("year")
    YEAR,
}

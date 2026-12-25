package com.jobhunter2.rules

import com.jobhunter2.analysis.Analysis
import com.jobhunter2.analysis.ContractFact
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Exclusivity
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.LanguageLevel
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.MinRate
import com.jobhunter2.analysis.RateFact
import com.jobhunter2.analysis.Region
import com.jobhunter2.analysis.StopFactor
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.analysis.Workload
import com.jobhunter2.analysis.WorkloadFact
import com.jobhunter2.analysis.wireName

/**
 * Compares facts with the user's criteria (FR-7…FR-13). No LLM and no network: the same input always gives the same answer.
 */
fun evaluate(facts: Facts, criteria: Criteria): Analysis {
    val outcomes = Field.entries.associateWith { check(it, facts, criteria) }
    val stopFactors =
        outcomes.mapNotNull { (field, outcome) ->
            (outcome as? Outcome.Stop)?.let { StopFactor(field, it.criterion) }
        }
    val verdict =
        when {
            stopFactors.isNotEmpty() -> Verdict.STOP
            Outcome.Clarify in outcomes.values -> Verdict.CLARIFY
            else -> Verdict.FIT
        }
    val questions = outcomes.filterValues { it == Outcome.Ask || it == Outcome.Clarify }.keys.toList()
    return Analysis(verdict, stopFactors, questions)
}

private sealed interface Outcome {
    data object Pass : Outcome

    /** A question for the recruiter, the verdict stays. */
    data object Ask : Outcome

    /** A question, and the verdict cannot be [Verdict.FIT]. */
    data object Clarify : Outcome

    data class Stop(
        val criterion: List<String>,
    ) : Outcome
}

private fun check(field: Field, facts: Facts, criteria: Criteria): Outcome {
    val fact = facts[field]
    if (fact.isStated && !fact.isConfirmed) return Outcome.Clarify
    return when (field) {
        Field.WORK_MODE ->
            when {
                !fact.isStated -> Outcome.Ask
                facts.workMode.value in criteria.workModes -> Outcome.Pass
                else -> Outcome.Stop(criteria.workModes.map { it.wireName })
            }

        Field.REGION ->
            when (facts.region.value) {
                Region.NOT_STATED -> Outcome.Ask
                Region.OTHER_ONLY ->
                    Outcome.Stop(
                        listOf(Region.WORLDWIDE, Region.EUROPE, Region.POLAND).map { it.wireName },
                    )
                Region.WORLDWIDE, Region.EUROPE, Region.POLAND -> Outcome.Pass
            }

        Field.CONTRACT ->
            when {
                !fact.isStated -> Outcome.Ask
                facts.contract.value.any { it in criteria.contracts } -> Outcome.Pass
                else -> Outcome.Stop(criteria.contracts.map { it.wireName })
            }

        Field.POLISH -> checkLanguage(facts.polish.value, criteria.polish)

        Field.ENGLISH -> checkLanguage(facts.english.value, criteria.english)

        Field.WORKLOAD -> checkWorkload(facts.workload, criteria.maxHoursPerWeek)

        Field.RATE -> checkRate(facts.rate, facts.contract, criteria.minRate)

        Field.EXCLUSIVITY ->
            when {
                !criteria.needsParallelWork -> Outcome.Pass
                facts.exclusivity.value == Exclusivity.RESTRICTED -> Outcome.Stop(listOf(Exclusivity.ALLOWED.wireName))
                facts.exclusivity.value == Exclusivity.ALLOWED -> Outcome.Pass
                else -> Outcome.Ask
            }
    }
}

private fun checkLanguage(required: LanguageLevel, skill: LanguageSkill): Outcome {
    val needed =
        when (required) {
            LanguageLevel.NOT_STATED, LanguageLevel.NICE_TO_HAVE -> return Outcome.Pass
            LanguageLevel.REQUIRED_NO_LEVEL -> return Outcome.Clarify
            LanguageLevel.UP_TO_B1 -> LanguageSkill.UP_TO_B1
            LanguageLevel.B2 -> LanguageSkill.B2
            LanguageLevel.C1_PLUS -> LanguageSkill.C1_PLUS
        }
    return if (needed > skill) Outcome.Stop(listOf(skill.wireName)) else Outcome.Pass
}

private fun checkWorkload(fact: WorkloadFact, maxHours: Double?): Outcome {
    if (maxHours == null) return Outcome.Pass
    val minimum =
        when (fact.value) {
            Workload.NOT_STATED -> return Outcome.Ask
            Workload.EITHER -> return Outcome.Pass
            Workload.FULL_TIME -> fact.hoursMin ?: fact.hoursMax ?: FULL_TIME_HOURS
            Workload.PART_TIME -> fact.hoursMin
        }
    val maximum = fact.hoursMax
    return when {
        minimum != null && minimum > maxHours -> Outcome.Stop(listOf(maxHours.toPlainText()))
        minimum != null || maximum != null && maximum <= maxHours -> Outcome.Pass
        else -> Outcome.Ask
    }
}

private fun checkRate(fact: RateFact, contract: ContractFact, minRate: MinRate?): Outcome {
    // The minimum is for B2B. A salary under an employment contract cannot be compared with it.
    if (minRate == null || contract.value == setOf(ContractType.EMPLOYMENT)) return Outcome.Pass
    val required = plnPerHour(minRate.amount, minRate.currency, minRate.period) ?: return Outcome.Ask
    val min = plnPerHour(fact.min, fact.currency, fact.period)
    val max = plnPerHour(fact.max, fact.currency, fact.period)
    return when {
        max != null && max < required ->
            Outcome.Stop(listOf(minRate.amount.toPlainText(), minRate.currency.wireName, minRate.period.wireName))

        max != null || min != null && min >= required -> Outcome.Pass

        else -> Outcome.Ask
    }
}

private const val FULL_TIME_HOURS = 40.0

private fun Double.toPlainText(): String = if (this % 1.0 == 0.0) toLong().toString() else toString()

package com.jobhunter2.app.analysis

import android.content.res.Resources
import androidx.annotation.StringRes
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.Exclusivity
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.LanguageLevel
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.RateFact
import com.jobhunter2.analysis.Region
import com.jobhunter2.analysis.StopFactor
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.analysis.Workload
import com.jobhunter2.analysis.WorkloadFact
import com.jobhunter2.analysis.wireName
import com.jobhunter2.app.R
import com.jobhunter2.app.ui.language
import java.text.NumberFormat

/** Words for what the server sent. It decides, the app only translates (ADR-008). */
class FactWords(
    private val resources: Resources,
) {
    private val numbers = NumberFormat.getNumberInstance(resources.language).apply { maximumFractionDigits = 2 }

    fun field(field: Field): String =
        text(
            when (field) {
                Field.WORK_MODE -> R.string.field_work_mode
                Field.REGION -> R.string.field_region
                Field.CONTRACT -> R.string.field_contract
                Field.POLISH -> R.string.field_polish
                Field.ENGLISH -> R.string.field_english
                Field.WORKLOAD -> R.string.field_workload
                Field.RATE -> R.string.field_rate
                Field.EXCLUSIVITY -> R.string.field_exclusivity
            },
        )

    fun question(field: Field): String =
        text(
            when (field) {
                Field.WORK_MODE -> R.string.question_work_mode
                Field.REGION -> R.string.question_region
                Field.CONTRACT -> R.string.question_contract
                Field.POLISH -> R.string.question_polish
                Field.ENGLISH -> R.string.question_english
                Field.WORKLOAD -> R.string.question_workload
                Field.RATE -> R.string.question_rate
                Field.EXCLUSIVITY -> R.string.question_exclusivity
            },
        )

    fun fact(facts: Facts, field: Field): String =
        when (field) {
            Field.WORK_MODE -> text(facts.workMode.value.label)
            Field.REGION -> text(facts.region.value.label)
            Field.CONTRACT -> facts.contract.value.joinToString { text(it.label) }
            Field.POLISH -> text(facts.polish.value.label)
            Field.ENGLISH -> text(facts.english.value.label)
            Field.WORKLOAD -> workload(facts.workload)
            Field.RATE -> rate(facts.rate)
            Field.EXCLUSIVITY -> text(facts.exclusivity.value.label)
        }

    /** What the user accepts. A value of a newer server stays as it is. */
    fun criterion(stop: StopFactor): String =
        when (stop.field) {
            Field.WORK_MODE -> stop.criterion.words { name -> WorkMode.entries.find { it.wireName == name }?.label }
            Field.REGION -> stop.criterion.words { name -> Region.entries.find { it.wireName == name }?.label }
            Field.CONTRACT -> stop.criterion.words { name -> ContractType.entries.find { it.wireName == name }?.label }
            Field.POLISH, Field.ENGLISH ->
                stop.criterion.words { name -> LanguageSkill.entries.find { it.wireName == name }?.label }
            Field.EXCLUSIVITY ->
                stop.criterion.words { name ->
                    Exclusivity.entries.find { it.wireName == name }?.label
                }
            Field.WORKLOAD ->
                text(
                    R.string.workload_hours,
                    text(R.string.range_to, number(stop.criterion.firstOrNull())),
                )
            Field.RATE -> {
                val currency = Currency.entries.find { it.wireName == stop.criterion.getOrNull(1) }
                val period = Period.entries.find { it.wireName == stop.criterion.getOrNull(2) }
                money(text(R.string.range_from, number(stop.criterion.firstOrNull())), currency, period)
            }
        }

    /** All criteria in one line, for the profile. */
    fun criteria(criteria: Criteria): String =
        listOfNotNull(
            criteria.workModes.sorted().joinToString { text(it.label) },
            criteria.contracts.sorted().joinToString { text(it.label) },
            text(R.string.criteria_value, field(Field.POLISH), text(criteria.polish.label)),
            text(R.string.criteria_value, field(Field.ENGLISH), text(criteria.english.label)),
            criteria.maxHoursPerWeek?.let {
                text(
                    R.string.workload_hours,
                    text(R.string.range_to, numbers.format(it)),
                )
            },
            criteria.minRate?.let {
                money(text(R.string.range_from, numbers.format(it.amount)), it.currency, it.period)
            },
            if (criteria.needsParallelWork) text(R.string.criteria_parallel) else null,
        ).joinToString(" · ")

    private fun workload(fact: WorkloadFact): String {
        val hours = range(fact.hoursMin, fact.hoursMax)?.let { text(R.string.workload_hours, it) }
        return listOfNotNull(text(fact.value.label), hours).joinToString()
    }

    private fun rate(fact: RateFact): String {
        if (!fact.isStated) return text(R.string.fact_not_stated)
        val amount = range(fact.min, fact.max) ?: return text(R.string.rate_stated)
        return money(amount, fact.currency, fact.period)
    }

    private fun money(amount: String, currency: Currency?, period: Period?): String {
        val currencyText = if (currency == Currency.OTHER) text(R.string.currency_other) else currency?.name
        return listOfNotNull(amount, currencyText, period?.let { text(it.label) }).joinToString(" ")
    }

    private fun range(min: Double?, max: Double?): String? =
        when {
            min == null && max == null -> null
            max == null -> text(R.string.range_from, numbers.format(min))
            min == null -> text(R.string.range_to, numbers.format(max))
            min == max -> numbers.format(min)
            else -> text(R.string.range, numbers.format(min), numbers.format(max))
        }

    private fun number(text: String?): String = text?.toDoubleOrNull()?.let { numbers.format(it) } ?: text.orEmpty()

    private fun List<String>.words(label: (String) -> Int?): String =
        joinToString { name -> label(name)?.let { text(it) } ?: name }

    private fun text(
        @StringRes id: Int,
        vararg arguments: Any,
    ): String = resources.getString(id, *arguments)
}

internal val WorkMode.label: Int
    get() =
        when (this) {
            WorkMode.REMOTE -> R.string.work_mode_remote
            WorkMode.REMOTE_WITH_VISITS -> R.string.work_mode_remote_with_visits
            WorkMode.HYBRID -> R.string.work_mode_hybrid
            WorkMode.OFFICE -> R.string.work_mode_office
            WorkMode.NOT_STATED -> R.string.fact_not_stated
        }

private val Region.label: Int
    get() =
        when (this) {
            Region.WORLDWIDE -> R.string.region_worldwide
            Region.EUROPE -> R.string.region_europe
            Region.POLAND -> R.string.region_poland
            Region.OTHER_ONLY -> R.string.region_other_only
            Region.NOT_STATED -> R.string.fact_not_stated
        }

internal val ContractType.label: Int
    get() =
        when (this) {
            ContractType.B2B -> R.string.contract_b2b
            ContractType.EMPLOYMENT -> R.string.contract_employment
            ContractType.OTHER -> R.string.contract_other
            ContractType.NOT_STATED -> R.string.fact_not_stated
        }

private val LanguageLevel.label: Int
    get() =
        when (this) {
            LanguageLevel.C1_PLUS -> R.string.level_c1_plus
            LanguageLevel.B2 -> R.string.level_b2
            LanguageLevel.UP_TO_B1 -> R.string.level_up_to_b1
            LanguageLevel.REQUIRED_NO_LEVEL -> R.string.level_required_no_level
            LanguageLevel.NICE_TO_HAVE -> R.string.level_nice_to_have
            LanguageLevel.NOT_STATED -> R.string.fact_not_stated
        }

internal val LanguageSkill.label: Int
    get() =
        when (this) {
            LanguageSkill.NONE -> R.string.level_none
            LanguageSkill.UP_TO_B1 -> R.string.level_up_to_b1
            LanguageSkill.B2 -> R.string.level_b2
            LanguageSkill.C1_PLUS -> R.string.level_c1_plus
        }

private val Workload.label: Int
    get() =
        when (this) {
            Workload.FULL_TIME -> R.string.workload_full_time
            Workload.PART_TIME -> R.string.workload_part_time
            Workload.EITHER -> R.string.workload_either
            Workload.NOT_STATED -> R.string.fact_not_stated
        }

private val Exclusivity.label: Int
    get() =
        when (this) {
            Exclusivity.RESTRICTED -> R.string.exclusivity_restricted
            Exclusivity.ALLOWED -> R.string.exclusivity_allowed
            Exclusivity.NOT_STATED -> R.string.fact_not_stated
        }

internal val Period.label: Int
    get() =
        when (this) {
            Period.HOUR -> R.string.period_hour
            Period.DAY -> R.string.period_day
            Period.MONTH -> R.string.period_month
            Period.YEAR -> R.string.period_year
        }

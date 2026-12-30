package com.jobhunter2.app.presentation.analysis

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

/** Words for what the server sent. It decides, the app only translates (ADR-008). */
class FactWords(
    private val words: Words,
) {
    fun field(field: Field): String =
        text(
            when (field) {
                Field.WORK_MODE -> Word.FIELD_WORK_MODE
                Field.REGION -> Word.FIELD_REGION
                Field.CONTRACT -> Word.FIELD_CONTRACT
                Field.POLISH -> Word.FIELD_POLISH
                Field.ENGLISH -> Word.FIELD_ENGLISH
                Field.WORKLOAD -> Word.FIELD_WORKLOAD
                Field.RATE -> Word.FIELD_RATE
                Field.EXCLUSIVITY -> Word.FIELD_EXCLUSIVITY
            },
        )

    fun question(field: Field): String =
        text(
            when (field) {
                Field.WORK_MODE -> Word.QUESTION_WORK_MODE
                Field.REGION -> Word.QUESTION_REGION
                Field.CONTRACT -> Word.QUESTION_CONTRACT
                Field.POLISH -> Word.QUESTION_POLISH
                Field.ENGLISH -> Word.QUESTION_ENGLISH
                Field.WORKLOAD -> Word.QUESTION_WORKLOAD
                Field.RATE -> Word.QUESTION_RATE
                Field.EXCLUSIVITY -> Word.QUESTION_EXCLUSIVITY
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
                    Word.WORKLOAD_HOURS,
                    text(Word.RANGE_TO, number(stop.criterion.firstOrNull())),
                )
            Field.RATE -> {
                val currency = Currency.entries.find { it.wireName == stop.criterion.getOrNull(1) }
                val period = Period.entries.find { it.wireName == stop.criterion.getOrNull(2) }
                money(text(Word.RANGE_FROM, number(stop.criterion.firstOrNull())), currency, period)
            }
        }

    /** All criteria in one line, for the profile. */
    fun criteria(criteria: Criteria): String =
        listOfNotNull(
            criteria.workModes.sorted().joinToString { text(it.label) },
            criteria.contracts.sorted().joinToString { text(it.label) },
            text(Word.CRITERIA_VALUE, field(Field.POLISH), text(criteria.polish.label)),
            text(Word.CRITERIA_VALUE, field(Field.ENGLISH), text(criteria.english.label)),
            criteria.maxHoursPerWeek?.let {
                text(
                    Word.WORKLOAD_HOURS,
                    text(Word.RANGE_TO, words.number(it)),
                )
            },
            criteria.minRate?.let {
                money(text(Word.RANGE_FROM, words.number(it.amount)), it.currency, it.period)
            },
            if (criteria.needsParallelWork) text(Word.CRITERIA_PARALLEL) else null,
        ).joinToString(" · ")

    private fun workload(fact: WorkloadFact): String {
        val hours = range(fact.hoursMin, fact.hoursMax)?.let { text(Word.WORKLOAD_HOURS, it) }
        return listOfNotNull(text(fact.value.label), hours).joinToString()
    }

    private fun rate(fact: RateFact): String {
        if (!fact.isStated) return text(Word.FACT_NOT_STATED)
        val amount = range(fact.min, fact.max) ?: return text(Word.RATE_STATED)
        return money(amount, fact.currency, fact.period)
    }

    private fun money(amount: String, currency: Currency?, period: Period?): String {
        val currencyText = if (currency == Currency.OTHER) text(Word.CURRENCY_OTHER) else currency?.name
        return listOfNotNull(amount, currencyText, period?.let { text(it.label) }).joinToString(" ")
    }

    private fun range(min: Double?, max: Double?): String? =
        when {
            min == null -> max?.let { text(Word.RANGE_TO, words.number(it)) }
            max == null -> text(Word.RANGE_FROM, words.number(min))
            min == max -> words.number(min)
            else -> text(Word.RANGE, words.number(min), words.number(max))
        }

    private fun number(text: String?): String = text?.toDoubleOrNull()?.let { words.number(it) } ?: text.orEmpty()

    private fun List<String>.words(label: (String) -> Word?): String =
        joinToString { name -> label(name)?.let { text(it) } ?: name }

    private fun text(word: Word, vararg arguments: String): String = words.text(word, *arguments)
}

val WorkMode.label: Word
    get() =
        when (this) {
            WorkMode.REMOTE -> Word.WORK_MODE_REMOTE
            WorkMode.REMOTE_WITH_VISITS -> Word.WORK_MODE_REMOTE_WITH_VISITS
            WorkMode.HYBRID -> Word.WORK_MODE_HYBRID
            WorkMode.OFFICE -> Word.WORK_MODE_OFFICE
            WorkMode.NOT_STATED -> Word.FACT_NOT_STATED
        }

private val Region.label: Word
    get() =
        when (this) {
            Region.WORLDWIDE -> Word.REGION_WORLDWIDE
            Region.EUROPE -> Word.REGION_EUROPE
            Region.POLAND -> Word.REGION_POLAND
            Region.OTHER_ONLY -> Word.REGION_OTHER_ONLY
            Region.NOT_STATED -> Word.FACT_NOT_STATED
        }

val ContractType.label: Word
    get() =
        when (this) {
            ContractType.B2B -> Word.CONTRACT_B2B
            ContractType.EMPLOYMENT -> Word.CONTRACT_EMPLOYMENT
            ContractType.OTHER -> Word.CONTRACT_OTHER
            ContractType.NOT_STATED -> Word.FACT_NOT_STATED
        }

private val LanguageLevel.label: Word
    get() =
        when (this) {
            LanguageLevel.C1_PLUS -> Word.LEVEL_C1_PLUS
            LanguageLevel.B2 -> Word.LEVEL_B2
            LanguageLevel.UP_TO_B1 -> Word.LEVEL_UP_TO_B1
            LanguageLevel.REQUIRED_NO_LEVEL -> Word.LEVEL_REQUIRED_NO_LEVEL
            LanguageLevel.NICE_TO_HAVE -> Word.LEVEL_NICE_TO_HAVE
            LanguageLevel.NOT_STATED -> Word.FACT_NOT_STATED
        }

val LanguageSkill.label: Word
    get() =
        when (this) {
            LanguageSkill.NONE -> Word.LEVEL_NONE
            LanguageSkill.UP_TO_B1 -> Word.LEVEL_UP_TO_B1
            LanguageSkill.B2 -> Word.LEVEL_B2
            LanguageSkill.C1_PLUS -> Word.LEVEL_C1_PLUS
        }

private val Workload.label: Word
    get() =
        when (this) {
            Workload.FULL_TIME -> Word.WORKLOAD_FULL_TIME
            Workload.PART_TIME -> Word.WORKLOAD_PART_TIME
            Workload.EITHER -> Word.WORKLOAD_EITHER
            Workload.NOT_STATED -> Word.FACT_NOT_STATED
        }

private val Exclusivity.label: Word
    get() =
        when (this) {
            Exclusivity.RESTRICTED -> Word.EXCLUSIVITY_RESTRICTED
            Exclusivity.ALLOWED -> Word.EXCLUSIVITY_ALLOWED
            Exclusivity.NOT_STATED -> Word.FACT_NOT_STATED
        }

val Period.label: Word
    get() =
        when (this) {
            Period.HOUR -> Word.PERIOD_HOUR
            Period.DAY -> Word.PERIOD_DAY
            Period.MONTH -> Word.PERIOD_MONTH
            Period.YEAR -> Word.PERIOD_YEAR
        }

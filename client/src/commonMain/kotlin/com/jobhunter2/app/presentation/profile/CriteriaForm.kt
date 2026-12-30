package com.jobhunter2.app.presentation.profile

import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.HOURS_PER_WEEK
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.MinRate
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.WorkMode
import kotlinx.serialization.Serializable
import kotlin.math.roundToLong

/** What the user has entered, also when it is not complete. Nothing is chosen for them (spec 004, FR-4). */
@Serializable
data class CriteriaForm(
    val workModes: Set<WorkMode> = emptySet(),
    val contracts: Set<ContractType> = emptySet(),
    val polish: LanguageSkill? = null,
    val english: LanguageSkill? = null,
    val hours: String = "",
    val rate: String = "",
    val currency: Currency = Currency.PLN,
    val period: Period = Period.HOUR,
    val needsParallelWork: Boolean = false,
) {
    val isComplete get() = workModes.isNotEmpty() && contracts.isNotEmpty() && polish != null && english != null

    /** An early hint. The server checks everything again (ADR-008). */
    val isHoursWrong get() = hours.isNotBlank() && hours.toNumber()?.let { it in HOURS_PER_WEEK } != true
    val isRateWrong get() = rate.isNotBlank() && rate.toNumber()?.let { it > 0 } != true

    /** Null when the form cannot be saved. */
    fun toCriteria(): Criteria? {
        if (!isComplete || isHoursWrong || isRateWrong) return null
        return Criteria(
            workModes = workModes,
            contracts = contracts,
            polish = polish ?: return null,
            english = english ?: return null,
            maxHoursPerWeek = hours.toNumber(),
            minRate = rate.toNumber()?.let { MinRate(it, currency, period) },
            needsParallelWork = needsParallelWork,
        )
    }

    companion object {
        fun of(criteria: Criteria) =
            CriteriaForm(
                workModes = criteria.workModes,
                contracts = criteria.contracts,
                polish = criteria.polish,
                english = criteria.english,
                hours = criteria.maxHoursPerWeek?.toText().orEmpty(),
                rate =
                    criteria.minRate
                        ?.amount
                        ?.toText()
                        .orEmpty(),
                currency = criteria.minRate?.currency ?: Currency.PLN,
                period = criteria.minRate?.period ?: Period.HOUR,
                needsParallelWork = criteria.needsParallelWork,
            )
    }
}

/**
 * "24,000" is 24 in one country and 24 thousand in another, so three digits after the point are a mistake (FR-5).
 * Not `\d`: it also takes digits that [toDouble] cannot read.
 */
private val number = Regex("""[0-9]{1,9}([.,][0-9]{0,2})?""")

/** "24 000" is clear. */
private fun String.toNumber(): Double? =
    filterNot { it.isWhitespace() || it == '\u00a0' || it == '\u202f' }
        .takeIf(number::matches)
        ?.replace(',', '.')
        ?.toDouble()

/** The form takes two digits after the point, so the server has no more of them. */
private fun Double.toText(): String {
    val hundredths = (this * 100).roundToLong()
    val rest = (hundredths % 100).toString().padStart(2, '0').trimEnd('0')
    return "${hundredths / 100}" + if (rest.isEmpty()) "" else ".$rest"
}

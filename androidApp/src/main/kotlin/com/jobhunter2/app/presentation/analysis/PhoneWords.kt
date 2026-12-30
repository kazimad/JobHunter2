package com.jobhunter2.app.presentation.analysis

import android.content.res.Resources
import androidx.annotation.StringRes
import com.jobhunter2.app.R
import com.jobhunter2.app.presentation.analysis.FactWords
import com.jobhunter2.app.presentation.analysis.Word
import com.jobhunter2.app.presentation.analysis.Words
import com.jobhunter2.app.presentation.ui.language
import java.text.NumberFormat

fun FactWords(resources: Resources): FactWords = FactWords(PhoneWords(resources))

private class PhoneWords(
    private val resources: Resources,
) : Words {
    private val numbers = NumberFormat.getNumberInstance(resources.language).apply { maximumFractionDigits = 2 }

    override fun text(word: Word, vararg arguments: String): String = resources.getString(word.id, *arguments)

    override fun number(value: Double): String = numbers.format(value)
}

/** Not by its name at run time: the compiler finds a text that is missing, and the release keeps the ones that are here. */
@get:StringRes
val Word.id: Int
    get() =
        when (this) {
            Word.FIELD_WORK_MODE -> R.string.field_work_mode
            Word.FIELD_REGION -> R.string.field_region
            Word.FIELD_CONTRACT -> R.string.field_contract
            Word.FIELD_POLISH -> R.string.field_polish
            Word.FIELD_ENGLISH -> R.string.field_english
            Word.FIELD_WORKLOAD -> R.string.field_workload
            Word.FIELD_RATE -> R.string.field_rate
            Word.FIELD_EXCLUSIVITY -> R.string.field_exclusivity
            Word.QUESTION_WORK_MODE -> R.string.question_work_mode
            Word.QUESTION_REGION -> R.string.question_region
            Word.QUESTION_CONTRACT -> R.string.question_contract
            Word.QUESTION_POLISH -> R.string.question_polish
            Word.QUESTION_ENGLISH -> R.string.question_english
            Word.QUESTION_WORKLOAD -> R.string.question_workload
            Word.QUESTION_RATE -> R.string.question_rate
            Word.QUESTION_EXCLUSIVITY -> R.string.question_exclusivity
            Word.WORKLOAD_HOURS -> R.string.workload_hours
            Word.RANGE -> R.string.range
            Word.RANGE_TO -> R.string.range_to
            Word.RANGE_FROM -> R.string.range_from
            Word.CRITERIA_VALUE -> R.string.criteria_value
            Word.CRITERIA_PARALLEL -> R.string.criteria_parallel
            Word.FACT_NOT_STATED -> R.string.fact_not_stated
            Word.RATE_STATED -> R.string.rate_stated
            Word.CURRENCY_OTHER -> R.string.currency_other
            Word.WORK_MODE_REMOTE -> R.string.work_mode_remote
            Word.WORK_MODE_REMOTE_WITH_VISITS -> R.string.work_mode_remote_with_visits
            Word.WORK_MODE_HYBRID -> R.string.work_mode_hybrid
            Word.WORK_MODE_OFFICE -> R.string.work_mode_office
            Word.REGION_WORLDWIDE -> R.string.region_worldwide
            Word.REGION_EUROPE -> R.string.region_europe
            Word.REGION_POLAND -> R.string.region_poland
            Word.REGION_OTHER_ONLY -> R.string.region_other_only
            Word.CONTRACT_B2B -> R.string.contract_b2b
            Word.CONTRACT_EMPLOYMENT -> R.string.contract_employment
            Word.CONTRACT_OTHER -> R.string.contract_other
            Word.LEVEL_C1_PLUS -> R.string.level_c1_plus
            Word.LEVEL_B2 -> R.string.level_b2
            Word.LEVEL_UP_TO_B1 -> R.string.level_up_to_b1
            Word.LEVEL_REQUIRED_NO_LEVEL -> R.string.level_required_no_level
            Word.LEVEL_NICE_TO_HAVE -> R.string.level_nice_to_have
            Word.LEVEL_NONE -> R.string.level_none
            Word.WORKLOAD_FULL_TIME -> R.string.workload_full_time
            Word.WORKLOAD_PART_TIME -> R.string.workload_part_time
            Word.WORKLOAD_EITHER -> R.string.workload_either
            Word.EXCLUSIVITY_RESTRICTED -> R.string.exclusivity_restricted
            Word.EXCLUSIVITY_ALLOWED -> R.string.exclusivity_allowed
            Word.PERIOD_HOUR -> R.string.period_hour
            Word.PERIOD_DAY -> R.string.period_day
            Word.PERIOD_MONTH -> R.string.period_month
            Word.PERIOD_YEAR -> R.string.period_year
        }

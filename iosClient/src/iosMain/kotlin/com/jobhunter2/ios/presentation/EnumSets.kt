package com.jobhunter2.ios.presentation

import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.ContactKind
import com.jobhunter2.app.presentation.profile.CriteriaForm
import com.jobhunter2.app.presentation.profile.CvAnswer

// Swift gets one enum value correctly, but a list or a set of them stops the app: Swift export of Kotlin 2.5 cannot cast its elements
// (ADR-040). So such a set never goes to Swift. Swift asks about every value, and gives names back.

/** What the form shows at the start: the saved criteria, or nothing chosen. */
fun criteriaForm(saved: Criteria?): CriteriaForm = saved?.let(CriteriaForm::of) ?: CriteriaForm()

fun CriteriaForm.has(mode: WorkMode): Boolean = mode in workModes

fun CriteriaForm.has(contract: ContractType): Boolean = contract in contracts

/** The form with what the user has entered. The sets are names of [WorkMode] and [ContractType]. */
fun criteriaForm(
    workModes: List<String>,
    contracts: List<String>,
    polish: LanguageSkill?,
    english: LanguageSkill?,
    hours: String,
    rate: String,
    currency: Currency,
    period: Period,
    needsParallelWork: Boolean,
): CriteriaForm =
    CriteriaForm(
        workModes = workModes.map(WorkMode::valueOf).toSet(),
        contracts = contracts.map(ContractType::valueOf).toSet(),
        polish = polish,
        english = english,
        hours = hours,
        rate = rate,
        currency = currency,
        period = period,
        needsParallelWork = needsParallelWork,
    )

/** The server has removed contacts of this kind from the CV. */
fun CvAnswer.Saved.hasRemoved(kind: ContactKind): Boolean = kind in removed

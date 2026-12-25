package com.jobhunter2.rules

import com.jobhunter2.analysis.Analysis
import com.jobhunter2.analysis.ChoiceFact
import com.jobhunter2.analysis.ContractFact
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.Exclusivity
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.LanguageLevel
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.MinRate
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.RateAnswer
import com.jobhunter2.analysis.RateFact
import com.jobhunter2.analysis.Region
import com.jobhunter2.analysis.StopFactor
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.analysis.Workload
import com.jobhunter2.analysis.WorkloadFact
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Test names start with the acceptance criterion from `docs/specs/001-vacancy-analysis.md`. */
class RulesTest {
    private val criteria =
        Criteria(
            workModes = setOf(WorkMode.REMOTE),
            contracts = setOf(ContractType.B2B),
            polish = LanguageSkill.UP_TO_B1,
            english = LanguageSkill.B2,
            maxHoursPerWeek = 20.0,
            minRate = MinRate(120.0, Currency.PLN, Period.HOUR),
            needsParallelWork = true,
        )

    /** Every field is stated and fits [criteria]. */
    private val good =
        Facts(
            workMode = ChoiceFact(WorkMode.REMOTE, "fully remote"),
            region = ChoiceFact(Region.EUROPE, "anywhere in Europe"),
            contract = ContractFact(setOf(ContractType.B2B), "B2B contract"),
            polish = ChoiceFact(LanguageLevel.UP_TO_B1, "basic Polish"),
            english = ChoiceFact(LanguageLevel.B2, "English B2"),
            workload = WorkloadFact(Workload.PART_TIME, 20.0, 20.0, "20 hours a week"),
            rate = rate(max = 150.0),
            exclusivity = ChoiceFact(Exclusivity.ALLOWED, "bez wyłączności"),
        )

    private fun rate(
        min: Double? = null,
        max: Double? = null,
        currency: Currency = Currency.PLN,
        period: Period = Period.HOUR,
    ) = RateFact(RateAnswer.STATED, min, max, currency, period, "the rate")

    private fun assertFit(facts: Facts, vararg questions: Field, criteria: Criteria = this.criteria) =
        assertEquals(Analysis(Verdict.FIT, emptyList(), questions.toList()), evaluate(facts, criteria))

    private fun assertStop(facts: Facts, vararg fields: Field, criteria: Criteria = this.criteria): Analysis {
        val analysis = evaluate(facts, criteria)
        assertEquals(Verdict.STOP, analysis.verdict)
        assertEquals(fields.toList(), analysis.stopFactors.map { it.field })
        return analysis
    }

    @Test
    fun everythingStatedAndFits() = assertFit(good)

    @Test
    fun ac01_officeDaysStop() {
        val analysis =
            assertStop(
                good.copy(workMode = ChoiceFact(WorkMode.HYBRID, "2 days a week in the office")),
                Field.WORK_MODE,
            )
        assertEquals(listOf(StopFactor(Field.WORK_MODE, listOf("remote"))), analysis.stopFactors)
    }

    @Test
    fun ac02_missingContractAsksFirstAndStaysFit() =
        assertFit(
            good.copy(
                exclusivity = ChoiceFact(Exclusivity.NOT_STATED),
                contract = ContractFact(setOf(ContractType.NOT_STATED)),
            ),
            Field.CONTRACT,
            Field.EXCLUSIVITY,
        )

    @Test
    fun ac03_stopKeepsQuestions() {
        val analysis =
            assertStop(
                good.copy(
                    workMode = ChoiceFact(WorkMode.NOT_STATED),
                    contract = ContractFact(setOf(ContractType.EMPLOYMENT), "umowa o pracę"),
                ),
                Field.CONTRACT,
            )
        assertEquals(listOf(Field.WORK_MODE), analysis.questions)
    }

    @Test
    fun ac04_allStopFactorsAreShown() {
        assertStop(
            good.copy(
                workMode = ChoiceFact(WorkMode.OFFICE, "office in Kraków"),
                polish = ChoiceFact(LanguageLevel.C1_PLUS, "Polish C1"),
            ),
            Field.WORK_MODE,
            Field.POLISH,
        )
    }

    @Test
    fun ac05_niceToHaveLanguageIsIgnored() =
        assertFit(good.copy(polish = ChoiceFact(LanguageLevel.NICE_TO_HAVE, "mile widziany polski")))

    @Test
    fun ac06_unverifiedFactClarifiesButNeverStops() {
        val expected = Analysis(Verdict.CLARIFY, emptyList(), listOf(Field.WORK_MODE))
        val office = ChoiceFact(WorkMode.OFFICE, "invented quote", unverified = true)
        assertEquals(expected, evaluate(good.copy(workMode = office), criteria))
        assertEquals(expected, evaluate(good.copy(workMode = office.copy(quote = "", unverified = false)), criteria))
        assertStop(
            good.copy(workMode = office, region = ChoiceFact(Region.OTHER_ONLY, "US only")),
            Field.REGION,
        )
    }

    @Test
    fun ac08_newCriteriaGiveNewVerdictForTheSameFacts() {
        assertFit(good)
        assertStop(good, Field.RATE, criteria = criteria.copy(minRate = MinRate(200.0, Currency.PLN, Period.HOUR)))
    }

    @Test
    fun ac12_languageWithoutLevelClarifies() =
        assertEquals(
            Analysis(Verdict.CLARIFY, emptyList(), listOf(Field.POLISH)),
            evaluate(good.copy(polish = ChoiceFact(LanguageLevel.REQUIRED_NO_LEVEL, "Polish is required")), criteria),
        )

    @Test
    fun ac13_fullTimeWithoutHoursIsForty() {
        val facts = good.copy(workload = WorkloadFact(Workload.FULL_TIME, quote = "Full-time"))
        assertStop(facts, Field.WORKLOAD)
        assertFit(facts, criteria = criteria.copy(maxHoursPerWeek = 40.0))
    }

    @Test
    fun ac14_yearlySalaryIsConverted() {
        assertStop(good.copy(rate = rate(200_000.0, 200_000.0, period = Period.YEAR)), Field.RATE)
        assertFit(good.copy(rate = rate(250_000.0, 250_000.0, period = Period.YEAR)))
    }

    @Test
    fun ac15_employmentSalaryIsNotComparedWithB2bMinimum() {
        val both = criteria.copy(contracts = setOf(ContractType.B2B, ContractType.EMPLOYMENT))
        val low = good.copy(rate = rate(50.0, 60.0))
        assertFit(low.copy(contract = ContractFact(setOf(ContractType.EMPLOYMENT), "UoP")), criteria = both)
        assertStop(
            low.copy(contract = ContractFact(setOf(ContractType.B2B, ContractType.EMPLOYMENT), "UoP / B2B")),
            Field.RATE,
            criteria = both,
        )
    }

    @Test
    fun ac17_sameInputGivesSameAnswer() = assertEquals(evaluate(good, criteria), evaluate(good, criteria))

    @Test
    fun ac19_foreignCurrencyIsConverted() {
        assertStop(good.copy(rate = rate(25.0, 25.0, Currency.EUR)), Field.RATE)
        assertFit(good.copy(rate = rate(30.0, 30.0, Currency.EUR)))
    }

    @Test
    fun ac20_unknownCurrencyAsks() = assertFit(good.copy(rate = rate(1.0, 2.0, Currency.OTHER)), Field.RATE)

    @Test
    fun ac21_openUpperBoundAsks() {
        assertFit(good.copy(rate = rate(min = 100.0)), Field.RATE)
        assertFit(good.copy(rate = rate(min = 130.0)))
    }

    @Test
    fun ac22_partTimeWithoutHoursAsks() {
        assertFit(good.copy(workload = WorkloadFact(Workload.PART_TIME, quote = "part-time")), Field.WORKLOAD)
        assertStop(good.copy(workload = WorkloadFact(Workload.PART_TIME, 28.0, 28.0, "28 hours/week")), Field.WORKLOAD)
        assertFit(good.copy(workload = WorkloadFact(Workload.EITHER, quote = "full or part time")))
    }

    @Test
    fun ac23_unsetCriteriaAreNotAskedAbout() =
        assertFit(
            good.copy(
                workload = WorkloadFact(Workload.NOT_STATED),
                rate = RateFact(RateAnswer.NOT_STATED),
                exclusivity = ChoiceFact(Exclusivity.NOT_STATED),
            ),
            criteria = criteria.copy(maxHoursPerWeek = null, minRate = null, needsParallelWork = false),
        )

    @Test
    fun missingLanguagesAreNotRequired() =
        assertFit(
            good.copy(
                polish = ChoiceFact(LanguageLevel.NOT_STATED),
                english = ChoiceFact(LanguageLevel.NOT_STATED),
            ),
        )

    @Test
    fun restrictedParallelWorkStops() {
        val facts = good.copy(exclusivity = ChoiceFact(Exclusivity.RESTRICTED, "no other employment"))
        assertStop(facts, Field.EXCLUSIVITY)
        assertFit(facts, criteria = criteria.copy(needsParallelWork = false))
    }

    @Test
    fun emptyVacancyIsNeverAStop() {
        val analysis = evaluate(Facts(), criteria)
        assertNotEquals(Verdict.STOP, analysis.verdict)
        assertEquals(Field.entries - Field.POLISH - Field.ENGLISH, analysis.questions)
    }
}

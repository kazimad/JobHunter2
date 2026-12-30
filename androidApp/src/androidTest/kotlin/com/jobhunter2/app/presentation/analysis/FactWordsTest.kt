package com.jobhunter2.app.presentation.analysis

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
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
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.analysis.Workload
import com.jobhunter2.analysis.WorkloadFact
import com.jobhunter2.app.presentation.analysis.FactWords
import com.jobhunter2.app.presentation.ui.dateText
import com.jobhunter2.app.presentation.ui.dateTimeText
import com.jobhunter2.app.presentation.ui.language
import com.jobhunter2.app.presentation.ui.withLanguage
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

/** Spec 003, FR-4, FR-6 and NFR-2. */
class FactWordsTest {
    private val english = words("en")
    private val russian = words("ru")

    @Test
    fun everyValueHasWords() {
        val facts =
            WorkMode.entries.map { Field.WORK_MODE to Facts(workMode = ChoiceFact(it)) } +
                Region.entries.map { Field.REGION to Facts(region = ChoiceFact(it)) } +
                ContractType.entries.map { Field.CONTRACT to Facts(contract = ContractFact(setOf(it))) } +
                LanguageLevel.entries.map { Field.POLISH to Facts(polish = ChoiceFact(it)) } +
                Workload.entries.map { Field.WORKLOAD to Facts(workload = WorkloadFact(it)) } +
                Exclusivity.entries.map { Field.EXCLUSIVITY to Facts(exclusivity = ChoiceFact(it)) }
        for (words in listOf(english, russian)) {
            // Two values with the same words would be a mistake in the table.
            val seen = facts.map { (field, facts) -> field to words.fact(facts, field) }
            assertEquals(seen.distinct(), seen)
        }
    }

    @Test
    fun factsWithNumbers() {
        val contract = Facts(contract = ContractFact(setOf(ContractType.B2B, ContractType.EMPLOYMENT)))
        assertEquals("B2B, Трудовой договор", russian.fact(contract, Field.CONTRACT))

        val hours = Facts(workload = WorkloadFact(Workload.PART_TIME, hoursMin = 20.0, hoursMax = 25.5))
        assertEquals("Частичная, 20–25,5 ч в неделю", russian.fact(hours, Field.WORKLOAD))
        assertEquals("Part-time, 20–25.5 h a week", english.fact(hours, Field.WORKLOAD))

        assertRate("170 PLN в час", 170.0, 170.0, Currency.PLN, Period.HOUR)
        assertRate("140–170 PLN в час", 140.0, 170.0, Currency.PLN, Period.HOUR)
        assertRate("от 90 EUR в день", 90.0, null, Currency.EUR, Period.DAY)
        assertRate("до 90 USD", null, 90.0, Currency.USD, null)
        assertRate("90 в другой валюте в год", 90.0, 90.0, Currency.OTHER, Period.YEAR)
        assertRate("Указана, но неясно", null, null, Currency.PLN, Period.HOUR)
        assertEquals("В тексте не указано", russian.fact(Facts(), Field.RATE))

        val month = Facts(rate = RateFact(RateAnswer.STATED, 24000.0, 30000.0, Currency.PLN, Period.MONTH))
        assertEquals("24,000–30,000 PLN per month", english.fact(month, Field.RATE))
    }

    @Test
    fun criteria() {
        fun assertCriterion(expected: String, field: Field, vararg criterion: String) =
            assertEquals(expected, russian.criterion(StopFactor(field, criterion.toList())))
        assertCriterion("Удалённо, Удалённо, редкие визиты", Field.WORK_MODE, "remote", "remote_with_visits")
        assertCriterion("B2B", Field.CONTRACT, "b2b")
        assertCriterion("До B1", Field.POLISH, "up_to_b1")
        assertCriterion("Не знаю", Field.POLISH, "none")
        assertCriterion("до 40 ч в неделю", Field.WORKLOAD, "40")
        assertCriterion("от 130 PLN в час", Field.RATE, "130", "PLN", "hour")
        assertCriterion("Разрешена", Field.EXCLUSIVITY, "allowed")
        // A newer server knows more than this version of the app.
        assertCriterion("Европа, moon", Field.REGION, "europe", "moon")
        assertCriterion("от 5 в час", Field.RATE, "5", "XYZ", "hour")
        for (field in Field.entries) russian.criterion(StopFactor(field, emptyList()))
    }

    /** AC-38. */
    @Test
    fun anUnknownLanguageOfTheSystemGivesEnglishWordsNumbersAndDates() {
        val german = context("de").resources
        assertEquals(Locale.ENGLISH, german.language)
        assertEquals("Region", FactWords(german).field(Field.REGION))
        assertEquals("Second job", FactWords(german).field(Field.EXCLUSIVITY))
        val now = time(2026, 12, 25, 10, 20)
        assertEquals("December 25", dateText(now, german.language, now))
    }

    @Test
    fun datesAreShortAndClear() {
        val now = time(2026, 12, 25, 15, 5)
        val russian = Locale.forLanguageTag("ru")
        assertEquals("25 декабря", dateText(now, russian, now))
        // Newer versions of Android put a space here that does not break a line.
        val lastYear = dateText(time(2025, 12, 3, 0, 0), russian, now).replace('\u00a0', ' ').replace('\u202f', ' ')
        assertEquals("3 декабря 2025 г.", lastYear)
        assertEquals("25 декабря в 15:05", dateTimeText(now, russian, is24Hour = true, now).replace(", ", " в "))
        // Some versions of Android put a narrow space here.
        val american = dateTimeText(now, Locale.ENGLISH, is24Hour = false, now).replace('\u202f', ' ')
        assertEquals("December 25 at 3:05 PM", american.replace(", ", " at "))
    }

    /** Spec 004, AC-38. */
    @Test
    fun criteriaInOneLine() {
        val few =
            Criteria(
                setOf(WorkMode.HYBRID, WorkMode.REMOTE),
                setOf(ContractType.B2B),
                LanguageSkill.NONE,
                LanguageSkill.B2,
            )
        assertEquals(
            "Удалённо, Гибрид · B2B · Польский язык: Не знаю · Английский язык: B2",
            russian.criteria(few),
        )
        val all =
            few.copy(
                maxHoursPerWeek = 37.5,
                minRate = MinRate(1250.0, Currency.EUR, Period.DAY),
                needsParallelWork = true,
            )
        assertEquals(
            "Remote, Hybrid · B2B · Polish: I do not know it · English: B2 · up to 37.5 h a week · " +
                "from 1,250 EUR per day · I need a second job",
            english.criteria(all),
        )
    }

    private fun assertRate(expected: String, min: Double?, max: Double?, currency: Currency?, period: Period?) =
        assertEquals(
            expected,
            russian.fact(Facts(rate = RateFact(RateAnswer.STATED, min, max, currency, period)), Field.RATE),
        )

    private fun words(language: String) = FactWords(context(language).resources)

    private fun context(language: String): Context =
        InstrumentationRegistry
            .getInstrumentation()
            .targetContext
            .withLanguage(Locale.forLanguageTag(language))

    private fun time(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
        LocalDateTime
            .of(year, month, day, hour, minute)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toKotlinInstant()
}

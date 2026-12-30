package com.jobhunter2.app.presentation.profile

import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.MinRate
import com.jobhunter2.analysis.Period
import com.jobhunter2.app.CRITERIA
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Spec 004, FR-1, FR-4 and FR-5. */
class CriteriaFormTest {
    private val form = CriteriaForm.of(CRITERIA)

    /** AC-2. */
    @Test
    fun `nothing is chosen for the user`() {
        assertNull(CriteriaForm().toCriteria())
        assertFalse(CriteriaForm().isComplete)
        val missing =
            listOf(
                form.copy(workModes = emptySet()),
                form.copy(contracts = emptySet()),
                form.copy(polish = null),
                form.copy(english = null),
            )
        for (form in missing) assertNull(form.toCriteria())
    }

    @Test
    fun `the saved criteria come back the same`() {
        val full =
            CRITERIA.copy(
                maxHoursPerWeek = 37.5,
                minRate = MinRate(24_000.0, Currency.EUR, Period.MONTH),
                needsParallelWork = true,
            )
        assertEquals("37.5" to "24000", CriteriaForm.of(full).let { it.hours to it.rate })
        for (criteria in listOf(CRITERIA, full)) assertEquals(criteria, CriteriaForm.of(criteria).toCriteria())
    }

    /** AC-37. */
    @Test
    fun `hours are from 1 to 80`() {
        for (hours in listOf("0", "0.99", "80.01", "81", "abc", "-5", "1e1", "37,555", "٣")) {
            assertTrue(form.copy(hours = hours).isHoursWrong, hours)
            assertNull(form.copy(hours = hours).toCriteria(), hours)
        }
        val good = mapOf("1" to 1.0, "80" to 80.0, "37.5" to 37.5, "37,5" to 37.5, "37," to 37.0, " 40 " to 40.0)
        for ((text, hours) in good) assertEquals(hours, form.copy(hours = text).toCriteria()?.maxHoursPerWeek, text)
        assertNull(form.copy(hours = " ").toCriteria()?.maxHoursPerWeek)
    }

    /** AC-37: "24,000" must not become 24. */
    @Test
    fun `a rate is above zero and has no separators of thousands`() {
        for (rate in listOf("0", "0,00", "24,000", "24.000", "24,000.50", "-1", "1234567890", "NaN")) {
            assertTrue(form.copy(rate = rate).isRateWrong, rate)
            assertNull(form.copy(rate = rate).toCriteria(), rate)
        }
        val good =
            mapOf(
                "110" to 110.0,
                "110,50" to 110.5,
                "0,5" to 0.5,
                "24 000" to 24_000.0,
                "24\u00a0000" to 24_000.0,
            )
        for ((text, rate) in good) {
            val filled = form.copy(rate = text, currency = Currency.GBP, period = Period.YEAR)
            assertEquals(MinRate(rate, Currency.GBP, Period.YEAR), filled.toCriteria()?.minRate, text)
        }
        // The currency and the period mean nothing without an amount.
        assertNull(form.copy(currency = Currency.USD).toCriteria()?.minRate)
    }
}

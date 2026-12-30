package com.jobhunter2.app.domain.applications

import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.Change
import com.jobhunter2.app.time
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Spec 003, FR-14. */
class NextStepTest {
    private val today = LocalDate(2026, 12, 25)
    private val date = LocalDate(2026, 12, 28)
    private val deciding = Application(ApplicationStatus.DECIDING, time("2026-12-20T10:00:00Z"))

    @Test
    fun `ac18 and ac19 the date depends on the new status`() {
        val withDate = deciding.copy(nextStepOn = date)
        val expected =
            mapOf(
                ApplicationStatus.DECIDING to (Change.Keep to Change.Keep),
                ApplicationStatus.APPLIED to (Change.To(LocalDate(2027, 1, 1)) to Change.Keep),
                ApplicationStatus.INTERVIEW to (Change.To(null) to Change.To(null)),
                ApplicationStatus.OFFER to (Change.To(null) to Change.To(null)),
                ApplicationStatus.REJECTED to (Change.To(null) to Change.To(null)),
                ApplicationStatus.SKIPPED to (Change.To(null) to Change.To(null)),
            )
        for (status in ApplicationStatus.entries) {
            val (without, with) = expected.getValue(status)
            assertEquals(ApplicationPatch(status, without), deciding.moveTo(status, today), "$status without a date")
            assertEquals(ApplicationPatch(status, with), withDate.moveTo(status, today), "$status with a date")
        }
    }

    @Test
    fun `the reason stays only while the date is the one that the app has chosen`() {
        val applied = Application(ApplicationStatus.APPLIED, time("2026-12-25T10:00:00Z"), LocalDate(2027, 1, 1))
        assertTrue(applied.isStepAfterAWeek)
        assertFalse(applied.copy(nextStepOn = date).isStepAfterAWeek)
        assertFalse(applied.copy(nextStepOn = null).isStepAfterAWeek)
        assertFalse(applied.copy(status = ApplicationStatus.INTERVIEW).isStepAfterAWeek)
    }
}

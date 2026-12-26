package com.jobhunter2.app.storage

import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.analysis.Requirement
import com.jobhunter2.api.CvMatch
import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class JsonConvertersTest {
    private val converters = JsonConverters()

    /** Spec 006, FR-35: the CV is not on the phone, so pieces of it are not there either. */
    @Test
    fun `a saved comparison has answers without quotes from the CV`() {
        val kotlin = Requirement(Importance.MUST, MatchAnswer.HAVE, "Kotlin", "written in Kotlin since 2019")
        val rust = Requirement(Importance.NICE, MatchAnswer.MISSING, "Rust", unverified = true)
        val match = CvMatch(MatchStatus.DONE, requirements = listOf(kotlin, rust))

        val saved = converters.fromVacancy(Vacancy("1", VacancyStatus.DONE, cvMatch = match))

        assertFalse("since 2019" in saved, saved)
        val requirements = converters.toVacancy(saved).cvMatch?.requirements
        assertEquals(listOf(kotlin.copy(cvQuote = null), rust), requirements)
    }

    /** What the app saved before the server could compare. */
    @Test
    fun `an old analysis has no comparison`() {
        assertNull(converters.toVacancy("""{"id":"1","status":"done"}""").cvMatch)
    }
}

package com.jobhunter2.app.domain.applications

import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.CvMatch
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.domain.applications.reminderTime
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** An application of the list: what the server sent, with the changes that it does not have yet. */
data class SavedApplication(
    val id: String,
    val summary: ApplicationSummary,
    /** The verdict is about old criteria (spec 004, FR-10). It is in the database, because it must survive a restart. */
    val isOutdated: Boolean = false,
    /** The step on this day needs no reminder: it has come, or it was too late for it when the date appeared (FR-22). */
    val remindedOn: LocalDate? = null,
) {
    /** When the reminder has to come. Null when there is nothing to wait for. */
    val reminderAt: Instant? get() = summary.application.waitingStep(remindedOn)?.reminderTime()
}

/** Everything about one application. [analysis] is null until the user has opened it with a network. */
data class OpenApplication(
    val summary: ApplicationSummary,
    val analysis: Vacancy?,
    val isOutdated: Boolean?,
    val remindedOn: LocalDate? = null,
) {
    /** The app has not reminded of the next step yet. */
    val isReminderAhead: Boolean get() = summary.application.waitingStep(remindedOn) != null

    /** An analysis that still runs is only in the list, so it cannot stay here after the list knows its end. */
    val vacancy: Vacancy?
        get() =
            analysis ?: summary.vacancy
                .takeIf { it.status == VacancyStatus.PROCESSING }
                ?.let { Vacancy(summary.id, it.status, sourceUrl = it.sourceUrl) }
}

/** The day of the next step, if its reminder has not come yet. */
private fun Application.waitingStep(remindedOn: LocalDate?) = nextStepOn.takeIf { it != remindedOn }

/** The CV is not on the phone, so pieces of it are not there either (spec 006, FR-35). */
fun Vacancy.withoutCvQuotes(): Vacancy = copy(cvMatch = cvMatch?.withoutCvQuotes())

fun CvMatch.withoutCvQuotes(): CvMatch = copy(requirements = requirements?.map { it.copy(cvQuote = null) })

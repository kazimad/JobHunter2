package com.jobhunter2.app.domain.applications

import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.Change
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** An answer usually comes within a week. After that it is worth asking. */
private val WAIT_FOR_ANSWER = DatePeriod(days = 7)

fun Clock.today(): LocalDate = now().localDate()

fun Instant.localDate(): LocalDate = toLocalDateTime(TimeZoneContext.System.currentTimeZone()).date

/** The hour is the same for everybody (spec 003, FR-20). The time zone is the one where the phone is now. */
fun LocalDate.reminderTime(): Instant =
    atTime(9, 0).toInstant(TimeZoneContext.System.currentTimeZone(), TransitionHandler.USE_OFFSET_BEFORE)

/** Another status changes the date of the next step (spec 003, FR-14). It has to work without a network, so the app does it. */
fun Application.moveTo(status: ApplicationStatus, today: LocalDate) =
    ApplicationPatch(
        status = status,
        nextStepOn =
            when (status) {
                ApplicationStatus.DECIDING -> Change.Keep
                ApplicationStatus.APPLIED ->
                    if (nextStepOn == null) Change.To(today + WAIT_FOR_ANSWER) else Change.Keep
                // The date was about the previous stage.
                ApplicationStatus.INTERVIEW, ApplicationStatus.OFFER,
                ApplicationStatus.REJECTED, ApplicationStatus.SKIPPED,
                -> Change.To(null)
            },
    )

/** The app has chosen the date itself, so it explains why. */
val Application.isStepAfterAWeek: Boolean
    get() = status == ApplicationStatus.APPLIED && nextStepOn == statusChangedAt.localDate() + WAIT_FOR_ANSWER

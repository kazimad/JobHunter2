package com.jobhunter2.app.storage

import androidx.room3.ColumnInfo
import androidx.room3.ColumnTypeConverter
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.CvMatch
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.applyTo
import com.jobhunter2.app.applications.reminderTime
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlin.time.Instant

/** A row of the list: what the server sent, with the changes that it does not have yet. */
@Entity(tableName = "applications")
data class SavedApplication(
    @PrimaryKey val id: String,
    val summary: ApplicationSummary,
    /** The verdict is about old criteria (spec 004, FR-10). It is in the database, because it must survive a restart. */
    @ColumnInfo(name = "is_outdated") val isOutdated: Boolean = false,
    /** The step on this day needs no reminder: it has come, or it was too late for it when the date appeared (FR-22). */
    @ColumnInfo(name = "reminded_on") val remindedOn: LocalDate? = null,
) {
    /** When the reminder has to come. Null when there is nothing to wait for. */
    val reminderAt: Instant? get() = summary.application.waitingStep(remindedOn)?.reminderTime()
}

/** The day of the next step, if its reminder has not come yet. */
private fun Application.waitingStep(remindedOn: LocalDate?) = nextStepOn.takeIf { it != remindedOn }

/**
 * A finished analysis that the user has opened. [Vacancy.application] is always null here, it is in [SavedApplication].
 * The comparison is [withoutCvQuotes].
 */
@Entity(tableName = "analyses")
data class SavedAnalysis(
    @PrimaryKey val id: String,
    val vacancy: Vacancy,
    @ColumnInfo(name = "is_outdated") val isOutdated: Boolean = false,
)

/** What the user did and the server does not know yet. The numbers keep the order of the user. */
@Entity(tableName = "changes")
data class PendingChange(
    @PrimaryKey(autoGenerate = true) val number: Long = 0,
    @ColumnInfo(name = "application_id") val applicationId: String,
    /** Null deletes the application. */
    val patch: ApplicationPatch?,
)

/** One row: when the list came from the server the last time. Without it an empty list means that nobody has asked yet. */
@Entity(tableName = "list_refresh")
data class ListRefresh(
    val time: Long,
    @PrimaryKey val id: Int = 0,
)

/** Everything about one application. [analysis] is null until the user has opened it with a network. */
data class OpenApplication(
    val summary: ApplicationSummary,
    @ColumnInfo(name = "vacancy") val analysis: Vacancy?,
    @ColumnInfo(name = "is_outdated") val isOutdated: Boolean?,
    @ColumnInfo(name = "reminded_on") val remindedOn: LocalDate? = null,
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

/** The database keeps the same JSON as the server sends, so a new field needs no migration. */
class JsonConverters {
    @ColumnTypeConverter
    fun fromSummary(value: ApplicationSummary): String = json.encodeToString(value)

    @ColumnTypeConverter
    fun toSummary(value: String): ApplicationSummary = json.decodeFromString(value)

    @ColumnTypeConverter
    fun fromVacancy(value: Vacancy): String = json.encodeToString(value)

    @ColumnTypeConverter
    fun toVacancy(value: String): Vacancy = json.decodeFromString(value)

    @ColumnTypeConverter
    fun fromPatch(value: ApplicationPatch): String = json.encodeToString(value)

    @ColumnTypeConverter
    fun toPatch(value: String): ApplicationPatch = json.decodeFromString(value)

    @ColumnTypeConverter
    fun fromDate(value: LocalDate): String = value.toString()

    @ColumnTypeConverter
    fun toDate(value: String): LocalDate = LocalDate.parse(value)

    private companion object {
        val json =
            Json {
                ignoreUnknownKeys = true
                coerceInputValues = true
            }
    }
}

/** Null when one of [changes] deletes the application. */
fun ApplicationSummary.with(changes: List<PendingChange>): ApplicationSummary? {
    val own = changes.filter { it.applicationId == id }
    if (own.any { it.patch == null }) return null
    return copy(application = own.fold(application) { application, change -> application.with(change.patch!!) })
}

/** The rules of a status are already in the patch (FR-14), so there is nothing to decide here. */
private fun Application.with(patch: ApplicationPatch): Application {
    val newStatus = patch.status ?: status
    return Application(
        status = newStatus,
        statusChangedAt = patch.changedAt?.takeIf { newStatus != status } ?: statusChangedAt,
        nextStepOn = patch.nextStepOn.applyTo(nextStepOn),
        note = patch.note.applyTo(note),
    )
}

/** The CV is not on the phone, so pieces of it are not there either (spec 006, FR-35). */
fun Vacancy.withoutCvQuotes(): Vacancy = copy(cvMatch = cvMatch?.withoutCvQuotes())

fun CvMatch.withoutCvQuotes(): CvMatch = copy(requirements = requirements?.map { it.copy(cvQuote = null) })

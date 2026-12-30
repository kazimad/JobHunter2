package com.jobhunter2.app.data.storage

import androidx.room3.ColumnInfo
import androidx.room3.ColumnTypeConverter
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.applyTo
import com.jobhunter2.app.domain.applications.OpenApplication
import com.jobhunter2.app.domain.applications.SavedApplication
import com.jobhunter2.app.domain.applications.withoutCvQuotes
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json

/** [SavedApplication] in the database. */
@Entity(tableName = "applications")
data class SavedApplicationRow(
    @PrimaryKey val id: String,
    val summary: ApplicationSummary,
    @ColumnInfo(name = "is_outdated") val isOutdated: Boolean = false,
    @ColumnInfo(name = "reminded_on") val remindedOn: LocalDate? = null,
) {
    fun toApplication() = SavedApplication(id, summary, isOutdated, remindedOn)
}

/**
 * A finished analysis that the user has opened. [Vacancy.application] is always null here, it is in [SavedApplicationRow].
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

/** [OpenApplication] as a query finds it. */
data class OpenApplicationRow(
    val summary: ApplicationSummary,
    @ColumnInfo(name = "vacancy") val analysis: Vacancy?,
    @ColumnInfo(name = "is_outdated") val isOutdated: Boolean?,
    @ColumnInfo(name = "reminded_on") val remindedOn: LocalDate? = null,
) {
    fun toApplication() = OpenApplication(summary, analysis, isOutdated, remindedOn)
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

package com.jobhunter2.app.data.storage

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.CvMatch
import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancySummary
import com.jobhunter2.app.domain.applications.reminderTime
import com.jobhunter2.app.domain.applications.withoutCvQuotes
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/**
 * The first part is for the app, the second one only for the first. Everything that the server sends is saved together with the
 * changes that it does not have yet.
 */
@Dao
interface ApplicationDao {
    @Query("select * from applications")
    fun watchAll(): Flow<List<SavedApplicationRow>>

    @Query("select time from list_refresh")
    fun watchRefresh(): Flow<Long?>

    @Query(
        """
        select a.summary, a.reminded_on, n.vacancy, n.is_outdated
        from applications a left join analyses n on n.id = a.id
        where a.id = :id
        """,
    )
    fun watch(id: String): Flow<OpenApplicationRow?>

    @Query("select * from changes order by number")
    suspend fun changes(): List<PendingChange>

    /** The whole list of the server. What is not there is deleted. */
    @Transaction
    suspend fun replaceAll(summaries: List<ApplicationSummary>, now: Instant) {
        val changes = changes()
        val old = all().associateBy { it.id }
        deleteApplications()
        insertApplications(summaries.mapNotNull { it.with(changes) }.map { SavedApplicationRow(it, old[it.id], now) })
        deleteLostAnalyses()
        insertRefresh(ListRefresh(now.toEpochMilliseconds()))
    }

    /** One vacancy that the server sent. */
    @Transaction
    suspend fun save(vacancy: Vacancy, now: Instant) {
        val row = find(vacancy.id)
        val old = row?.summary
        val application = vacancy.application ?: old?.application ?: Application(ApplicationStatus.DECIDING, now)
        val summary =
            ApplicationSummary(vacancy.id, application, vacancy.summary(old?.vacancy?.createdAt ?: now))
                .with(changes()) ?: return
        insertApplications(listOf(SavedApplicationRow(summary, row, now)))
        if (vacancy.status == VacancyStatus.PROCESSING) {
            deleteAnalysis(vacancy.id)
        } else {
            insertAnalysis(SavedAnalysis(vacancy.id, vacancy.copy(application = null).withoutCvQuotes()))
        }
    }

    /** The user changed the application. */
    @Transaction
    suspend fun change(id: String, patch: ApplicationPatch, now: Instant) {
        val change = PendingChange(applicationId = id, patch = patch)
        insertChange(change)
        find(id)?.let { row -> insertApplications(listOf(row.with(row.summary.with(listOf(change))!!, now))) }
    }

    /** The user deleted the application. The server will not need its other changes. */
    @Transaction
    suspend fun deleteLater(id: String) {
        forget(id)
        insertChange(PendingChange(applicationId = id, patch = null))
    }

    /** The server made [change] and answered with [application]. */
    @Transaction
    suspend fun finish(change: PendingChange, application: Application, now: Instant) {
        deleteChange(change.number)
        val row = find(change.applicationId) ?: return
        val summary = row.summary.copy(application = application).with(changes()) ?: return
        insertApplications(listOf(row.with(summary, now)))
    }

    /** The user has seen the reminders of [steps], or could not see them without a permission. */
    @Transaction
    suspend fun reminded(steps: List<ApplicationSummary>) =
        steps.forEach { step -> step.application.nextStepOn?.let { setReminded(step.id, it) } }

    /** The server does not have it any more. */
    @Transaction
    suspend fun forget(id: String) {
        deleteApplication(id)
        deleteAnalysis(id)
        deleteChanges(id)
    }

    /** The criteria are new, so every verdict here is old. */
    @Transaction
    suspend fun outdateAll() {
        outdateApplications()
        outdateAnalyses()
    }

    /** The CV is new or gone, so every comparison here is old. Only the server knows the new ones. */
    @Transaction
    suspend fun forgetComparisons() {
        for (row in analyses()) {
            if (row.vacancy.cvMatch != null) insertAnalysis(row.copy(vacancy = row.vacancy.copy(cvMatch = null)))
        }
    }

    /** The server has said yes. The old answers stay on the screen until the new ones come. */
    @Transaction
    suspend fun comparisonStarted(id: String) {
        val row = analysis(id) ?: return
        val old = row.vacancy.cvMatch
        val match =
            CvMatch(
                status = MatchStatus.PROCESSING,
                outdated = old?.outdated ?: false,
                matchedAt = old?.matchedAt,
                requirements = old?.requirements,
            )
        insertAnalysis(row.copy(vacancy = row.vacancy.copy(cvMatch = match)))
    }

    @Query("select * from analyses where id = :id")
    suspend fun analysis(id: String): SavedAnalysis?

    @Query("select * from analyses")
    suspend fun analyses(): List<SavedAnalysis>

    @Query("select * from applications")
    suspend fun all(): List<SavedApplicationRow>

    @Query("update applications set reminded_on = :date where id = :id")
    suspend fun setReminded(id: String, date: LocalDate)

    @Query("select * from applications where id = :id")
    suspend fun find(id: String): SavedApplicationRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertApplications(rows: List<SavedApplicationRow>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnalysis(row: SavedAnalysis)

    @Insert
    suspend fun insertChange(change: PendingChange)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRefresh(refresh: ListRefresh)

    @Query("delete from applications")
    suspend fun deleteApplications()

    @Query("delete from applications where id = :id")
    suspend fun deleteApplication(id: String)

    @Query("delete from analyses where id = :id")
    suspend fun deleteAnalysis(id: String)

    @Query("delete from analyses where id not in (select id from applications)")
    suspend fun deleteLostAnalyses()

    @Query("delete from changes where application_id = :id")
    suspend fun deleteChanges(id: String)

    @Query("delete from changes where number = :number")
    suspend fun deleteChange(number: Long)

    @Query("update applications set is_outdated = 1")
    suspend fun outdateApplications()

    @Query("update analyses set is_outdated = 1")
    suspend fun outdateAnalyses()
}

/** The server has sent [summary], so its verdict is fresh. [old] is the row that it replaces. */
private fun SavedApplicationRow(summary: ApplicationSummary, old: SavedApplicationRow?, now: Instant) =
    (old ?: SavedApplicationRow(summary.id, summary)).copy(isOutdated = false).with(summary, now, isNew = old == null)

/** A date that appears after 9:00 of its day is late for a reminder: the user sees the step in the list (FR-22). */
private fun SavedApplicationRow.with(
    summary: ApplicationSummary,
    now: Instant,
    isNew: Boolean = false,
): SavedApplicationRow {
    val date = summary.application.nextStepOn
    if (!isNew && date == this.summary.application.nextStepOn) return copy(summary = summary)
    return copy(summary = summary, remindedOn = date?.takeIf { it.reminderTime() <= now })
}

/** The same row as the server makes for the list. */
private fun Vacancy.summary(createdAt: Instant) =
    VacancySummary(
        status = status,
        verdict = verdict,
        stopCount = stopFactors.orEmpty().size,
        reason = reason,
        title = title,
        company = company,
        sourceUrl = sourceUrl,
        createdAt = createdAt,
        analyzedAt = analyzedAt,
    )

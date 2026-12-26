package com.jobhunter2.server.db

import com.jobhunter2.analysis.wireName
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.VacancySummary
import com.jobhunter2.server.changedBy
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import java.sql.ResultSet
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.time.toJavaInstant

/** What the person decided about every vacancy (spec 003). A vacancy of somebody else is like no vacancy (spec 005, FR-20). */
class ApplicationStore(
    private val database: Database,
) {
    /** The newest first: an id grows with the time. */
    suspend fun all(account: UUID): List<ApplicationSummary> =
        database.transaction { connection ->
            connection.query(
                """
                select v.id, v.status, v.reason, v.source_url, v.created_at, v.analyzed_at, $APPLICATION_COLUMNS,
                       f.title, f.company, r.verdict, jsonb_array_length(r.stop_factors) as stop_count
                from vacancies v
                left join facts f on f.vacancy_id = v.id
                left join verdicts r on r.vacancy_id = v.id
                where v.account_id = ?
                order by v.id desc
                """,
                account,
            ) { row ->
                ApplicationSummary(
                    id = row.getString("id"),
                    application = readApplication(row),
                    vacancy =
                        VacancySummary(
                            status = row.getEnum("status")!!,
                            verdict = row.getEnum("verdict"),
                            stopCount = row.getInt("stop_count"),
                            reason = row.getEnum("reason"),
                            title = row.getString("title"),
                            company = row.getString("company"),
                            sourceUrl = row.getString("source_url"),
                            createdAt = row.getInstant("created_at")!!,
                            analyzedAt = row.getInstant("analyzed_at"),
                        ),
                )
            }
        }

    /** Returns null when there is no such vacancy. A new status leaves a row for the metric (FR-29). */
    suspend fun change(account: UUID, id: UUID, patch: ApplicationPatch): Application? =
        database.transaction { connection ->
            val (old, new) =
                connection.queryOne(
                    """
                    select $APPLICATION_COLUMNS, v.created_at, now() as now
                    from vacancies v where v.id = ? and v.account_id = ? for update
                    """,
                    id,
                    account,
                ) { row ->
                    val old = readApplication(row)
                    old to old.changedBy(patch, row.getInstant("created_at")!!, row.getInstant("now")!!)
                } ?: return@transaction null

            val changedAt = new.statusChangedAt.toJavaInstant().atOffset(ZoneOffset.UTC)
            if (new.status != old.status) {
                connection.update(
                    "insert into status_changes (vacancy_id, old_status, new_status, changed_at) values (?, ?, ?, ?)",
                    id,
                    old.status.wireName,
                    new.status.wireName,
                    changedAt,
                )
            }
            connection.queryOne(
                """
                update vacancies v
                set application_status = ?, application_status_changed_at = ?, next_step_on = ?, note = ?
                where v.id = ?
                returning $APPLICATION_COLUMNS
                """,
                new.status.wireName,
                changedAt,
                new.nextStepOn?.toJavaLocalDate(),
                new.note,
                id,
                read = ::readApplication,
            )
        }

    /** Deletes the vacancy with everything about it (FR-16). The price of its analysis stays in the journal. */
    suspend fun delete(account: UUID, id: UUID) {
        database.transaction { it.update("delete from vacancies where id = ? and account_id = ?", id, account) }
    }
}

/** For [readApplication]. The table `vacancies` must have the short name `v`. */
internal const val APPLICATION_COLUMNS =
    "v.application_status, v.application_status_changed_at, v.next_step_on, v.note"

internal fun readApplication(row: ResultSet) =
    Application(
        status = row.getEnum("application_status")!!,
        statusChangedAt = row.getInstant("application_status_changed_at")!!,
        nextStepOn = row.getObject("next_step_on", LocalDate::class.java)?.toKotlinLocalDate(),
        note = row.getString("note"),
    )

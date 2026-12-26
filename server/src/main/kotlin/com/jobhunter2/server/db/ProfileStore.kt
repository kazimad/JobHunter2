package com.jobhunter2.server.db

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.api.Change
import com.jobhunter2.rules.evaluate
import java.sql.ResultSet
import kotlin.time.Instant

data class StoredProfile(
    val criteria: Criteria?,
    val cv: String?,
    val updatedAt: Instant,
)

data class SavedProfile(
    val profile: StoredProfile,
    val changedVerdicts: Int,
)

/** The criteria and the CV of the only user (spec 004). */
class ProfileStore(
    private val database: Database,
    private val rules: Rules = ::evaluate,
) {
    suspend fun find(): StoredProfile? =
        database.transaction { it.queryOne("select criteria, cv, updated_at from profile", read = ::readProfile) }

    /** The profile, all verdicts and all comparisons change together or not at all (FR-7). [criteria] equal to null stay as they were. */
    suspend fun save(criteria: Criteria?, cv: Change<String>): SavedProfile =
        database.transaction { connection ->
            Lock.PROFILE.take(connection)
            val oldCv = connection.readCv()
            val profile =
                connection.queryOne(
                    """
                    insert into profile (criteria, cv) values (?::jsonb, ?)
                    on conflict (is_only) do update
                    set criteria = coalesce(excluded.criteria, profile.criteria),
                        cv = case when ? then excluded.cv else profile.cv end,
                        updated_at = now()
                    returning criteria, cv, updated_at
                    """,
                    criteria?.let { dbJson.encodeToString(it) },
                    (cv as? Change.To)?.value,
                    cv is Change.To,
                    read = ::readProfile,
                )!!
            val changedVerdicts = criteria?.let { connection.recalculate(it, rules).changed } ?: 0
            connection.updateMatches(oldCv, profile.cv)
            SavedProfile(profile, changedVerdicts)
        }

    /**
     * Deletes everything about the user (FR-22). Only the journal of analyses stays, without the vacancies: the daily limit
     * needs the prices (FR-24). An analysis that runs now finds no vacancy and saves only its price.
     */
    suspend fun deleteEverything() {
        database.transaction { connection ->
            Lock.PROFILE.take(connection)
            connection.update("delete from vacancies")
            connection.update("delete from page_loads")
            connection.update("delete from profile")
        }
    }

    private fun readProfile(row: ResultSet) =
        StoredProfile(
            criteria = row.getString("criteria")?.let { dbJson.decodeFromString(it) },
            cv = row.getString("cv"),
            updatedAt = row.getInstant("updated_at")!!,
        )
}

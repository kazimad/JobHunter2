package com.jobhunter2.server.db

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.api.Change
import com.jobhunter2.rules.evaluate
import java.sql.ResultSet
import java.util.UUID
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

/** The criteria and the CV of every person (spec 004). */
class ProfileStore(
    private val database: Database,
    private val rules: Rules = ::evaluate,
) {
    suspend fun find(account: UUID): StoredProfile? =
        database.transaction {
            it.queryOne(
                "select criteria, cv, updated_at from profile where account_id = ?",
                account,
                read = ::readProfile,
            )
        }

    /**
     * The profile, all verdicts and all comparisons of the person change together or not at all (FR-7).
     * [criteria] equal to null stay as they were.
     */
    suspend fun save(account: UUID, criteria: Criteria?, cv: Change<String>): SavedProfile =
        database.transaction { connection ->
            connection.holdProfile(account)
            val oldCv = connection.readCv(account)
            val profile =
                connection.queryOne(
                    """
                    insert into profile (account_id, criteria, cv) values (?, ?::jsonb, ?)
                    on conflict (account_id) do update
                    set criteria = coalesce(excluded.criteria, profile.criteria),
                        cv = case when ? then excluded.cv else profile.cv end,
                        updated_at = now()
                    returning criteria, cv, updated_at
                    """,
                    account,
                    criteria?.let { dbJson.encodeToString(it) },
                    (cv as? Change.To)?.value,
                    cv is Change.To,
                    read = ::readProfile,
                )!!
            val changedVerdicts = criteria?.let { connection.recalculate(account, it, rules).changed } ?: 0
            connection.updateMatches(account, oldCv, profile.cv)
            SavedProfile(profile, changedVerdicts)
        }

    private fun readProfile(row: ResultSet) =
        StoredProfile(
            criteria = row.getString("criteria")?.let { dbJson.decodeFromString(it) },
            cv = row.getString("cv"),
            updatedAt = row.getInstant("updated_at")!!,
        )
}

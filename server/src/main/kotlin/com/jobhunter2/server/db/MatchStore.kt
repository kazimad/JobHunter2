package com.jobhunter2.server.db

import com.jobhunter2.analysis.Requirement
import com.jobhunter2.api.CvMatch
import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.NoMatchReason
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.Matching
import com.jobhunter2.extraction.withoutLostQuotes
import java.sql.Connection
import java.sql.ResultSet
import java.util.UUID

/** One comparison of one vacancy. A later one, or one with another text, has another [id]. */
data class MatchTask(
    val account: UUID,
    val vacancy: UUID,
    val id: UUID,
)

/** What a comparison starts from. */
data class MatchInput(
    val text: String,
    val cv: String,
    /** One for the first time. More when a stop of the server interrupted the previous attempts. */
    val attempt: Int,
)

/** The answer to the button "compare". */
sealed interface MatchRequest {
    /** Null when the comparison is ready and the CV is the same, so there is nothing to do. */
    data class Accepted(
        val task: MatchTask?,
    ) : MatchRequest

    data object NoCv : MatchRequest

    data object NotAnalyzed : MatchRequest

    data object NoVacancy : MatchRequest
}

/** Reads and writes the comparisons of vacancies with the CV (spec 006). */
class MatchStore(
    private val database: Database,
    private val limits: DailyLimits,
) {
    /**
     * Starts a comparison, or finds the one that runs or is ready (section 6). A request that came twice costs nothing.
     * When the limit is reached, the exception leaves the previous comparison as it was.
     */
    suspend fun request(account: UUID, vacancy: UUID): MatchRequest =
        database.transaction { connection ->
            // The CV cannot change until the end.
            connection.shareProfile(account)
            connection.queryOne("select 1 from vacancies where id = ? and account_id = ?", vacancy, account) { true }
                ?: return@transaction MatchRequest.NoVacancy
            connection.queryOne("select 1 from facts where vacancy_id = ? for key share", vacancy) { true }
                ?: return@transaction MatchRequest.NotAnalyzed
            if (connection.readCv(account) == null) return@transaction MatchRequest.NoCv

            val started = connection.startMatch(account, vacancy)
            if (started != null) {
                connection.checkLimits(account, limits)
                return@transaction MatchRequest.Accepted(started)
            }
            // The same request can come after a crash, so a running comparison is returned too.
            val running =
                connection.queryOne(
                    "select task_id from cv_matches where vacancy_id = ? and status = 'processing'",
                    vacancy,
                ) { MatchTask(account, vacancy, it.getUuid("task_id")) }
            MatchRequest.Accepted(running)
        }

    /** The oldest first. */
    suspend fun unfinished(): List<MatchTask> =
        database.transaction {
            it.query(
                """
                select v.account_id, m.vacancy_id, m.task_id
                from cv_matches m join vacancies v on v.id = m.vacancy_id
                where m.status = 'processing' order by m.task_id
                """,
            ) { row -> MatchTask(row.getUuid("account_id"), row.getUuid("vacancy_id"), row.getUuid("task_id")) }
        }

    /** Counts one more attempt. Null when the comparison is not needed any more: the text, the CV or the vacancy is gone. */
    suspend fun begin(task: MatchTask): MatchInput? =
        database.transaction { connection ->
            connection.queryOne(
                """
                update cv_matches m set attempts = m.attempts + 1
                from vacancies v, profile p
                where m.vacancy_id = ? and m.task_id = ? and m.status = 'processing'
                  and v.id = m.vacancy_id and p.account_id = v.account_id and p.cv is not null
                returning v.text, p.cv, m.attempts
                """,
                task.vacancy,
                task.id,
            ) { MatchInput(it.getString("text"), it.getString("cv"), it.getInt("attempts")) }
        }

    /**
     * [cv] is the text that was compared. When it has changed since then, the result is out of date at once (FR-22).
     * When the vacancy, its text or the CV is gone, only the journal gets a row.
     */
    suspend fun saveDone(task: MatchTask, cv: String, result: Matching.Done) {
        database.transaction { connection ->
            connection.shareProfile(task.account)
            connection.addToJournal(task.account, task.vacancy, LlmWork.CV_MATCH, result.record)
            val current = connection.readCv(task.account) ?: return@transaction
            connection.update(
                """
                update cv_matches set status = 'done', requirements = ?::jsonb, matched_at = now(), outdated = ?
                where vacancy_id = ? and task_id = ? and status = 'processing'
                """,
                dbJson.encodeToString(result.requirements.withoutLostQuotes(current)),
                current != cv,
                task.vacancy,
                task.id,
            )
        }
    }

    /** The previous list stays, if there is one (FR-23). [record] is null when the LLM has not answered and the price is unknown. */
    suspend fun saveFailed(task: MatchTask, record: LlmRecord?) {
        database.transaction { connection ->
            if (record != null) connection.addToJournal(task.account, task.vacancy, LlmWork.CV_MATCH, record)
            connection.update(
                "update cv_matches set status = 'failed' where vacancy_id = ? and task_id = ? and status = 'processing'",
                task.vacancy,
                task.id,
            )
        }
    }
}

/** Lock the profile before it, unless an old CV is good enough. */
internal fun Connection.readCv(account: UUID): String? =
    queryOne("select cv from profile where account_id = ?", account) { it.getString("cv") }

/** Null when a comparison already runs, or it is ready and the CV is the same. The vacancy must have facts. */
internal fun Connection.startMatch(account: UUID, vacancy: UUID): MatchTask? =
    queryOne(
        """
        insert into cv_matches (vacancy_id, status) values (?, 'processing')
        on conflict (vacancy_id) do update
        set status = 'processing', task_id = excluded.task_id, attempts = 0, limit_reached_at = null
        where cv_matches.status in ('not_started', 'failed') or cv_matches.status = 'done' and cv_matches.outdated
        returning task_id
        """,
        vacancy,
    ) { MatchTask(account, vacancy, it.getUuid("task_id")) }

/** The same without a request of the user, so a reached limit is not an error: the analysis is saved anyway (FR-25). */
internal fun Connection.startMatchIfAffordable(account: UUID, vacancy: UUID, limits: DailyLimits): MatchTask? {
    val task = startMatch(account, vacancy) ?: return null
    if (limitReachedUntil(account, limits) == null) return task
    update("update cv_matches set status = 'not_started', limit_reached_at = now() where vacancy_id = ?", vacancy)
    return null
}

/**
 * Lock the profile before it, and do not touch the facts after it: a deletion takes the facts first and then their
 * comparisons, so the two would wait for each other. No comparison starts here: one saved CV would spend the money of the day (FR-2).
 */
internal fun Connection.updateMatches(account: UUID, oldCv: String?, newCv: String?) {
    if (oldCv == newCv) return
    if (newCv == null) {
        update("delete from cv_matches m using vacancies v where v.id = m.vacancy_id and v.account_id = ?", account)
        return
    }
    val lists =
        query(
            """
            select m.vacancy_id, m.requirements
            from cv_matches m join vacancies v on v.id = m.vacancy_id
            where v.account_id = ? and m.requirements is not null
            order by m.vacancy_id
            for update of m
            """,
            account,
        ) { it.getUuid("vacancy_id") to dbJson.decodeFromString<List<Requirement>>(it.getString("requirements")) }
    for ((vacancy, list) in lists) {
        update(
            "update cv_matches set outdated = true, requirements = ?::jsonb where vacancy_id = ?",
            dbJson.encodeToString(list.withoutLostQuotes(newCv)),
            vacancy,
        )
    }
}

/** For [readMatch]. The table `cv_matches` must have the short name `m`, and `vacancies` the short name `v`. */
internal const val MATCH_COLUMNS =
    """
    m.status as match_status, m.requirements, m.matched_at, m.outdated,
    case when m.limit_reached_at >= $TODAY then $TOMORROW end as limit_opens_at,
    exists (select from profile p where p.account_id = v.account_id and p.cv is not null) as has_cv,
    exists (select from profile p where p.account_id = v.account_id and p.criteria is not null) as has_criteria
    """

/** Only for a vacancy with facts. [isStop] tells that its verdict is `stop`. */
internal fun readMatch(row: ResultSet, isStop: Boolean): CvMatch {
    val status = row.getEnum<MatchStatus>("match_status") ?: MatchStatus.NOT_STARTED
    if (status == MatchStatus.NOT_STARTED) {
        // Tomorrow it is not true any more.
        val limitOpensAt = row.getInstant("limit_opens_at")
        val reason =
            when {
                !row.getBoolean("has_cv") -> NoMatchReason.NO_CV
                limitOpensAt != null -> NoMatchReason.LIMIT_REACHED
                isStop -> NoMatchReason.STOP_FACTOR
                !row.getBoolean("has_criteria") -> NoMatchReason.NO_CRITERIA
                else -> NoMatchReason.NOT_REQUESTED
            }
        return CvMatch(status, reason, limitOpensAt.takeIf { reason == NoMatchReason.LIMIT_REACHED })
    }
    return CvMatch(
        status = status,
        outdated = row.getBoolean("outdated"),
        matchedAt = row.getInstant("matched_at"),
        requirements = row.getString("requirements")?.let { dbJson.decodeFromString(it) },
    )
}

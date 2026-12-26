package com.jobhunter2.server.db

import com.jobhunter2.analysis.wireName
import com.jobhunter2.extraction.LlmRecord
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.sql.Connection
import java.util.UUID
import kotlin.time.Instant

private val log = LoggerFactory.getLogger("com.jobhunter2.server.db.Journal")

/** What the server pays for. [expectedUsd] is the average price, it stands for a price that is not known yet. */
internal enum class LlmWork(
    val code: String,
    val expectedUsd: BigDecimal,
) {
    /** Spec 001, NFR-2. */
    FACTS("facts", BigDecimal("0.02")),

    /** Spec 006, NFR-2. */
    CV_MATCH("cv_match", BigDecimal("0.04")),
}

/**
 * What the paid work of one UTC day may cost: of all people [together] (FR-20) and of every person (spec 005, FR-24).
 * Zero stops the work.
 */
class DailyLimits(
    val together: BigDecimal,
    val perPerson: BigDecimal = together,
)

/** A new work does not fit into the money for today (FR-20). Nothing is saved. The next day begins at [opensAt]. */
class LimitReachedException(
    val opensAt: Instant,
) : Exception()

/** The user can delete the vacancy during its analysis. When it is still there, it stays until the end of the transaction. */
internal fun Connection.holdVacancy(id: UUID): UUID? =
    queryOne("select id from vacancies where id = ? for update", id) { it.getUuid("id") }

/** The same for the person. Everybody who needs both takes the account first. */
internal fun Connection.holdAccount(id: UUID): UUID? =
    queryOne("select id from accounts where id = ? for key share", id) { it.getUuid("id") }

/** The money is spent even when the vacancy or the person is gone (spec 003, AC-24). */
internal fun Connection.addToJournal(account: UUID, vacancy: UUID, work: LlmWork, record: LlmRecord): UUID =
    queryOne(
        """
        insert into llm_runs
            (account_id, vacancy_id, kind, model, prompt_version, calls, input_tokens, output_tokens, cost_usd,
             duration_ms, error)
        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        returning id
        """,
        holdAccount(account),
        holdVacancy(vacancy),
        work.code,
        record.model,
        record.promptVersion,
        record.calls,
        record.inputTokens,
        record.outputTokens,
        record.costUsd.toBigDecimal(),
        record.durationMs,
        record.error?.wireName,
    ) { it.getUuid("id") }!!

/** Call it after the new work is written: it counts too, and the exception undoes it. */
internal fun Connection.checkLimits(account: UUID, limits: DailyLimits) {
    limitReachedUntil(account, limits)?.let { throw LimitReachedException(it) }
}

/** The UTC day of now, and the moment when the next one begins. A day of UTC always has 24 hours. */
internal const val TODAY = "date_trunc('day', now(), 'UTC')"
internal const val TOMORROW = "$TODAY + interval '24 hours'"

/**
 * Counts the finished and the running work of this UTC day (FR-20, spec 005, FR-24, spec 006, FR-25).
 * Returns null when all fits into both limits. Otherwise the time when the next day begins.
 * The lock lives until the end of the transaction. Without it, two requests at once would not see each other.
 */
internal fun Connection.limitReachedUntil(account: UUID, limits: DailyLimits): Instant? {
    query("select pg_advisory_xact_lock(?)", LIMIT_LOCK) { }
    val (facts, match) = LlmWork.FACTS.expectedUsd to LlmWork.CV_MATCH.expectedUsd
    val day =
        queryOne(
            """
            with work (account_id, usd) as (
                select account_id,
                       case when error = 'timeout' then greatest(cost_usd, case kind when 'facts' then ? else ? end)
                            else cost_usd end
                from llm_runs where finished_at >= $TODAY
                union all
                select account_id, ? from vacancies where status = 'processing'
                union all
                select v.account_id, ? from cv_matches m join vacancies v on v.id = m.vacancy_id where m.status = 'processing'
            )
            select coalesce(sum(usd), 0) as together, coalesce(sum(usd) filter (where account_id = ?), 0) as person,
                   $TOMORROW as next_day
            from work
            """,
            facts,
            match,
            facts,
            match,
            account,
        ) { Day(it.getBigDecimal("together"), it.getBigDecimal("person"), it.getInstant("next_day")!!) }!!
    if (day.together <= limits.together && day.person <= limits.perPerson) return null
    log.warn(
        "The daily limit is reached: with the new work {} of {} USD together, {} of {} USD for this person",
        day.together,
        limits.together,
        day.person,
        limits.perPerson,
    )
    return day.next
}

private class Day(
    val together: BigDecimal,
    val person: BigDecimal,
    val next: Instant,
)

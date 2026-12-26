package com.jobhunter2.server.db

import com.jobhunter2.analysis.wireName
import com.jobhunter2.extraction.LlmRecord
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.sql.Connection
import java.util.UUID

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

/** A new work does not fit into the money for today (FR-20). Nothing is saved. */
class LimitReachedException : Exception()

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
internal fun Connection.checkLimit(dailyLimitUsd: BigDecimal) {
    if (isLimitExceeded(dailyLimitUsd)) throw LimitReachedException()
}

/**
 * Counts the finished and the running work of this UTC day (FR-20, spec 006, FR-25).
 * The lock lives until the end of the transaction. Without it, two requests at once would not see each other.
 */
internal fun Connection.isLimitExceeded(dailyLimitUsd: BigDecimal): Boolean {
    query("select pg_advisory_xact_lock(?)", LIMIT_LOCK) { }
    val (facts, match) = LlmWork.FACTS.expectedUsd to LlmWork.CV_MATCH.expectedUsd
    val (spent, analyses, matches) =
        queryOne(
            """
            select
                (select coalesce(sum(case when error = 'timeout'
                                          then greatest(cost_usd, case kind when 'facts' then ? else ? end)
                                          else cost_usd end), 0)
                 from llm_runs where finished_at >= date_trunc('day', now(), 'UTC')) as spent,
                (select count(*) from vacancies where status = 'processing') as analyses,
                (select count(*) from cv_matches where status = 'processing') as matches
            """,
            facts,
            match,
        ) { Triple(it.getBigDecimal("spent"), it.getBigDecimal("analyses"), it.getBigDecimal("matches")) }!!
    val isExceeded = spent + analyses * facts + matches * match > dailyLimitUsd
    if (isExceeded) {
        log.warn(
            "The daily limit is reached: {} of {} USD, with the new one {} analyses and {} comparisons run",
            spent,
            dailyLimitUsd,
            analyses,
            matches,
        )
    }
    return isExceeded
}

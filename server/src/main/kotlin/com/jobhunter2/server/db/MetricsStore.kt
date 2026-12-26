package com.jobhunter2.server.db

import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.DecisionCount
import com.jobhunter2.api.Metrics
import com.jobhunter2.api.PeriodMetrics
import com.jobhunter2.api.StatusCount
import com.jobhunter2.api.WorkMetrics
import java.sql.Connection
import kotlin.time.Clock
import kotlin.time.Instant

private const val WEEKS = 12

/** The number of the last 28 days. The weeks have 1 to [WEEKS]. */
private const val RECENT = 0

private const val PAGES = "pages"

/**
 * The periods of the report (spec 007, section 3). The first parameter is the time of the report.
 * A week is written in hours: `7 days` follows the clock of the session, and in a zone with summer time it can be an hour longer.
 */
private const val PERIODS =
    """
    with report as (select ?::timestamptz as now),
    periods (number, starts, ends) as (
        select $RECENT, now - interval '672 hours', now from report
        union all
        select week, date_trunc('week', now, 'UTC') + (week - $WEEKS) * interval '168 hours',
               date_trunc('week', now, 'UTC') + (week - $WEEKS + 1) * interval '168 hours'
        from report, generate_series(1, $WEEKS) as week
    ),
    work (kind, finished_at, usd, ms, error) as (
        select kind, finished_at, cost_usd, duration_ms, error from llm_runs
        union all
        select '$PAGES', finished_at, 0, duration_ms, reason from page_loads
    )
    """

/** Counts the numbers for the report of the owner, of all people together (spec 007). */
class MetricsStore(
    private val database: Database,
) {
    suspend fun count(now: Instant = Clock.System.now()): Metrics =
        database.transaction { connection ->
            val work = connection.work(now)
            val periods =
                connection.query(
                    """
                    $PERIODS
                    select number, starts, count(d.vacancy_id) as vacancies, count(*) filter (where d.in_a_day) as decided
                    from periods
                    cross join report
                    left join vacancy_decisions d
                        on d.created_at >= starts and d.created_at < ends and d.created_at <= now - interval '24 hours'
                    group by number, starts
                    order by number
                    """,
                    now.toString(),
                ) { row ->
                    val kinds = work[row.getInt("number")].orEmpty()
                    PeriodMetrics(
                        from = row.getInstant("starts")!!,
                        decisions = DecisionCount(row.getInt("vacancies"), row.getInt("decided")),
                        facts = kinds[LlmWork.FACTS.code],
                        cvMatch = kinds[LlmWork.CV_MATCH.code],
                        pages = kinds[PAGES],
                    )
                }
            Metrics(now, recent = periods.first(), weeks = periods.drop(1), statuses = connection.statuses(now))
        }

    /** By the number of the period, then by the kind of the work. */
    private fun Connection.work(now: Instant): Map<Int, Map<String, WorkMetrics>> {
        val failures =
            query(
                """
                $PERIODS
                select number, kind, error, count(*) as count
                from periods join work on finished_at >= starts and finished_at < ends
                where error is not null
                group by number, kind, error
                order by count(*) desc, error
                """,
                now.toString(),
            ) { Triple(it.getInt("number"), it.getString("kind"), it.getString("error") to it.getInt("count")) }
                .groupBy({ (number, kind) -> number to kind }, { it.third })
        return query(
            """
            $PERIODS
            select number, kind, count(*) as count, sum(usd) as total, avg(usd) as average, max(usd) as max,
                   percentile_disc(0.5) within group (order by ms) as usual,
                   percentile_disc(0.95) within group (order by ms) as slow
            from periods join work on finished_at >= starts and finished_at < ends
            group by number, kind
            """,
            now.toString(),
        ) { row ->
            val (number, kind) = row.getInt("number") to row.getString("kind")
            Triple(
                number,
                kind,
                WorkMetrics(
                    count = row.getInt("count"),
                    totalUsd = row.getDouble("total"),
                    averageUsd = row.getDouble("average"),
                    maxUsd = row.getDouble("max"),
                    usualMs = row.getLong("usual"),
                    slowMs = row.getLong("slow"),
                    failures = failures[number to kind].orEmpty().toMap(),
                ),
            )
        }.groupBy { it.first }.mapValues { (_, rows) -> rows.associate { it.second to it.third } }
    }

    private fun Connection.statuses(now: Instant): List<StatusCount> =
        query(
            """
            $PERIODS
            select verdict, application_status, count(*) as count
            from periods
            join vacancies v on v.created_at >= starts and v.created_at < ends
            left join verdicts on verdicts.vacancy_id = v.id
            where number = $RECENT and v.status = 'done'
            group by verdict, application_status
            order by verdict, application_status
            """,
            now.toString(),
        ) {
            StatusCount(
                it.getEnum<Verdict>("verdict"),
                it.getEnum<ApplicationStatus>("application_status")!!,
                it.getInt("count"),
            )
        }
}

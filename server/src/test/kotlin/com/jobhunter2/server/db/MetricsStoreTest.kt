package com.jobhunter2.server.db

import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.DecisionCount
import com.jobhunter2.api.Metrics
import com.jobhunter2.api.PeriodMetrics
import com.jobhunter2.api.StatusCount
import com.jobhunter2.api.WorkMetrics
import com.jobhunter2.server.runCommand
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.util.TimeZone
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Test names start with the acceptance criterion from `docs/specs/007-metrics-report.md`. */
class MetricsStoreTest {
    private val database = TestDatabase.database
    private val metrics = MetricsStore(database)

    /** A Wednesday. Ten days before it the summer time has ended in Europe. */
    private val now = Instant.parse("2026-11-04T12:00:00Z")
    private val monday = Instant.parse("2026-11-02T00:00:00Z")

    @BeforeTest
    fun clean() =
        runTest {
            TestDatabase.clean()
            TestDatabase.setProfile(criteria = null)
        }

    @Test
    fun ac1_theShareOfDecisionsInADay() =
        runTest {
            val lastWeek = monday - 3.days
            for (time in listOf(1.hours, 23.hours, 25.hours)) decide(vacancy(lastWeek), after = time)
            vacancy(lastWeek)
            // Too young, too old, and not ready.
            decide(vacancy(now - 23.hours), after = 1.hours)
            decide(vacancy(now - 28.days - 1.minutes), after = 1.hours)
            decide(vacancy(lastWeek, status = "failed"), after = 1.hours)

            val count = metrics.count(now)

            assertEquals(DecisionCount(vacancies = 4, decided = 2), count.recent.decisions)
            assertEquals(DecisionCount(vacancies = 4, decided = 2), count.week(monday - 7.days).decisions)
            assertEquals(DecisionCount(vacancies = 0, decided = 0), count.week(monday).decisions)
            assertEquals(DecisionCount(vacancies = 1, decided = 1), count.week(monday - 28.days).decisions)
        }

    @Test
    fun ac1_theSameNumberAsTheMetricForAllTheTime() =
        runTest {
            val today = Clock.System.now()
            for (time in listOf(1.hours, 24.hours, 24.hours + 1.seconds)) decide(vacancy(today - 5.days), after = time)
            decide(vacancy(today - 23.hours), after = 1.hours)

            val all =
                database.transaction { connection ->
                    connection.queryOne("select vacancies, decided from decision_in_a_day") {
                        DecisionCount(it.getInt("vacancies"), it.getInt("decided"))
                    }
                }

            assertEquals(DecisionCount(vacancies = 3, decided = 2), all)
            assertEquals(all, metrics.count().recent.decisions)
        }

    @Test
    fun ac2_aWeekBeginsOnMondayOfUtc() =
        runTest {
            val before = TimeZone.getDefault()
            try {
                // A connection takes the zone of the computer when it opens.
                TimeZone.setDefault(TimeZone.getTimeZone("Europe/Warsaw"))
                Database(TestDatabase.config).use { warsaw ->
                    // Before and after the end of the summer time.
                    for (start in listOf(monday, monday - 14.days)) {
                        for (time in listOf(start - 1.minutes, start)) {
                            vacancy(time)
                            work(time)
                        }
                    }
                    val weeks = MetricsStore(warsaw).count(now).weeks

                    assertEquals(List(12) { monday - ((11 - it) * 7).days }, weeks.map { it.from })
                    assertEquals(List(8) { 0 } + listOf(1, 1, 1, 1), weeks.map { it.decisions.vacancies })
                    assertEquals(List(8) { null } + listOf(1, 1, 1, 1), weeks.map { it.facts?.count })
                }
            } finally {
                TimeZone.setDefault(before)
            }
        }

    @Test
    fun ac3_verdictsAndStatuses() =
        runTest {
            val time = now - 2.days
            repeat(2) { vacancy(time, verdict = Verdict.FIT, application = ApplicationStatus.SKIPPED) }
            vacancy(time, verdict = Verdict.STOP, application = ApplicationStatus.APPLIED)
            vacancy(time, application = ApplicationStatus.INTERVIEW)
            vacancy(time, status = "failed")
            vacancy(now - 29.days, verdict = Verdict.FIT)

            assertEquals(
                setOf(
                    StatusCount(Verdict.FIT, ApplicationStatus.SKIPPED, 2),
                    StatusCount(Verdict.STOP, ApplicationStatus.APPLIED, 1),
                    StatusCount(null, ApplicationStatus.INTERVIEW, 1),
                ),
                metrics.count(now).statuses.toSet(),
            )
        }

    @Test
    fun ac4_priceTimeAndFailuresOfEveryWork() =
        runTest {
            val time = now - 1.days
            for (number in 1..20) {
                val error = mapOf(3 to "timeout", 4 to "timeout", 20 to "refused")[number]
                work(time, usd = "0.0$number".take(5), ms = number * 1000L, error = error)
            }
            work(time, kind = "cv_match", usd = "0.05", ms = 40_000)
            work(now - 29.days, usd = "9", ms = 60_000)
            page(time, ms = 100)
            page(time, ms = 300, reason = "blocked")

            val recent = metrics.count(now).recent

            val prices = (1..20).map { "0.0$it".take(5).toDouble() }
            val facts = recent.facts!!
            assertEquals(prices.sum(), facts.totalUsd, 1e-9)
            assertEquals(prices.average(), facts.averageUsd, 1e-9)
            assertEquals(0.09, facts.maxUsd)
            assertEquals(20, facts.count)
            assertEquals(10_000 to 19_000L, facts.usualMs.toInt() to facts.slowMs)
            assertEquals(mapOf("timeout" to 2, "refused" to 1), facts.failures)
            assertEquals(WorkMetrics(1, 0.05, 0.05, 0.05, 40_000, 40_000), recent.cvMatch)
            assertEquals(WorkMetrics(2, 0.0, 0.0, 0.0, 100, 300, mapOf("blocked" to 1)), recent.pages)
        }

    @Test
    fun ac5_anEmptyDatabase() =
        runTest {
            val count = metrics.count(now)

            val empty = DecisionCount(vacancies = 0, decided = 0)
            assertEquals(PeriodMetrics(now - 28.days, empty), count.recent)
            assertEquals(List(12) { PeriodMetrics(monday - ((11 - it) * 7).days, empty) }, count.weeks)
            assertEquals(emptyList(), count.statuses)
        }

    /** The command of the server, as the script of the report calls it. */
    @Test
    fun ac6_onlyNumbersLeaveTheServer() =
        runTest {
            val id = vacancy(Clock.System.now() - 2.days, verdict = Verdict.FIT)
            database.transaction { connection ->
                connection.update(
                    """
                    update vacancies set text = 'SECRET text', source_url = 'https://secret.example/1', link_key = 'secret-key',
                        note = 'SECRET note'
                    """,
                )
                connection.update("update facts set title = 'SECRET title', company = 'SECRET company'")
            }
            page(Clock.System.now() - 1.days, ms = 100, site = "secret.example", vacancy = id)

            val lines = mutableListOf<String>()
            assertNull(runCommand(listOf("metrics"), AccountStore(database), metrics, lines::add))

            val answer = lines.single()
            assertFalse(answer.contains("secret", ignoreCase = true), answer)
            assertFalse(answer.contains("${TestDatabase.account}") || answer.contains("$id"), answer)
            assertEquals(
                1,
                Json
                    .decodeFromString<Metrics>(answer)
                    .recent.pages
                    ?.count,
            )
        }

    private fun Metrics.week(from: Instant): PeriodMetrics = weeks.single { it.from == from }

    private suspend fun vacancy(
        createdAt: Instant,
        status: String = "done",
        verdict: Verdict? = null,
        application: ApplicationStatus = ApplicationStatus.DECIDING,
    ): UUID {
        val id = UUID.randomUUID()
        database.transaction { connection ->
            connection.update(
                """
                insert into vacancies (id, account_id, text, status, created_at, application_status)
                values (?, ?, 'text', ?, ?::timestamptz, ?)
                """,
                id,
                TestDatabase.account,
                status,
                createdAt.toString(),
                application.name.lowercase(),
            )
        }
        if (verdict != null) {
            // Older than all periods: it must not count as a work of them.
            val run = work(now - 200.days)
            database.transaction { connection ->
                connection.update("insert into facts (vacancy_id, llm_run_id, facts) values (?, ?, '{}')", id, run)
                connection.update(
                    "insert into verdicts (vacancy_id, verdict, stop_factors, questions, criteria) values (?, ?, '[]', '[]', '{}')",
                    id,
                    verdict.name.lowercase(),
                )
            }
        }
        return id
    }

    private suspend fun decide(id: UUID, after: Duration) {
        database.transaction { connection ->
            connection.update(
                """
                insert into status_changes (vacancy_id, old_status, new_status, changed_at)
                select id, 'deciding', 'applied', created_at + ?::interval from vacancies where id = ?
                """,
                after.toIsoString(),
                id,
            )
        }
    }

    private suspend fun work(
        finishedAt: Instant,
        kind: String = "facts",
        usd: String = "0.01",
        ms: Long = 1000,
        error: String? = null,
    ): UUID {
        val id = UUID.randomUUID()
        database.transaction { connection ->
            connection.update(
                """
                insert into llm_runs (id, account_id, kind, finished_at, model, prompt_version, calls, input_tokens,
                    output_tokens, cost_usd, duration_ms, error)
                values (?, ?, ?, ?::timestamptz, 'model', 'version', 1, 1, 1, ?::numeric, ?, ?)
                """,
                id,
                TestDatabase.account,
                kind,
                finishedAt.toString(),
                usd,
                ms,
                error,
            )
        }
        return id
    }

    private suspend fun page(
        finishedAt: Instant,
        ms: Long,
        reason: String? = null,
        site: String = "example.com",
        vacancy: UUID? = null,
    ) {
        database.transaction { connection ->
            connection.update(
                """
                insert into page_loads (account_id, vacancy_id, finished_at, site, size_bytes, duration_ms, reason)
                values (?, ?, ?::timestamptz, ?, 1, ?, ?)
                """,
                TestDatabase.account,
                vacancy,
                finishedAt.toString(),
                site,
                ms,
                reason,
            )
        }
    }
}

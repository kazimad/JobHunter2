package com.jobhunter2.server.db

import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.CvMatch
import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.NoMatchReason
import com.jobhunter2.server.DatabaseConfig
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import java.math.BigDecimal
import java.sql.DriverManager
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** An update of the server must keep what the old version saved. */
class MigrationTest {
    @Test
    fun v6_savedVacanciesBecomeApplicationsAndTheirCriteriaBecomeTheProfile() {
        val config = emptyDatabase("from_v5")
        migrateTo("5", config)
        val vacancy = "0197a3c2-0000-7000-8000-000000000001"
        execute(
            config,
            """
            insert into vacancies (id, text, status, created_at, analyzed_at)
                values ('$vacancy', 'text', 'done', '2026-12-01T10:00:00Z', '2026-12-01T10:00:05Z');
            insert into llm_runs (id, model, prompt_version, calls, input_tokens, output_tokens, cost_usd, duration_ms)
                values ('$vacancy', 'm', 'p', 1, 1, 1, 0.01, 1);
            insert into facts (vacancy_id, llm_run_id, facts) values ('$vacancy', '$vacancy', '{}');
            insert into verdicts (vacancy_id, verdict, stop_factors, questions, criteria) values ('$vacancy', 'fit', '[]', '[]',
                '{"work_modes":["remote"],"contracts":["b2b"],"polish":"none","english":"b2","max_hours_per_week":null}');
            """,
        )
        Database(config).use { database ->
            database.migrate()
            runBlocking {
                val account = AccountStore(database).signIn("google-1").account
                val row = ApplicationStore(database).all(account).single()
                assertEquals(vacancy to Verdict.FIT, row.id to row.vacancy.verdict)
                assertEquals(ApplicationStatus.DECIDING, row.application.status)
                assertEquals("2026-12-01T10:00:00Z", row.application.statusChangedAt.toString())
                assertEquals(
                    setOf("REMOTE"),
                    ProfileStore(database)
                        .find(account)
                        ?.criteria
                        ?.workModes
                        ?.map { it.name }
                        ?.toSet(),
                )
                // The rules of this server do the rest at its start.
                assertEquals(1, VacancyStore(database, DailyLimits(BigDecimal.ONE)).recalculate())
            }
        }
    }

    /** Old analyses can be compared on request, and their prices stay prices of analyses. */
    @Test
    fun v7_savedAnalysesWaitForTheButton() {
        val config = emptyDatabase("from_v6")
        migrateTo("6", config)
        val vacancy = "0197a3c2-0000-7000-8000-000000000001"
        execute(
            config,
            """
            insert into vacancies (id, text, status, analyzed_at) values ('$vacancy', 'text', 'done', now());
            insert into llm_runs (id, model, prompt_version, calls, input_tokens, output_tokens, cost_usd, duration_ms)
                values ('$vacancy', 'm', 'p', 1, 1, 1, 0.01, 1);
            insert into facts (vacancy_id, llm_run_id, facts) values ('$vacancy', '$vacancy', '{}');
            insert into verdicts (vacancy_id, verdict, stop_factors, questions, criteria)
                values ('$vacancy', 'fit', '[]', '[]', '{}');
            insert into profile (criteria, cv) values ('{}', 'CV');
            """,
        )
        Database(config).use { database ->
            database.migrate()
            runBlocking {
                val id = UUID.fromString(vacancy)
                val account = AccountStore(database).signIn("google-1").account
                assertEquals(
                    CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.NOT_REQUESTED),
                    VacancyStore(database, DailyLimits(BigDecimal.ONE)).find(account, id)?.match,
                )
                val matches = MatchStore(database, DailyLimits(BigDecimal.ONE))
                assertEquals(emptyList(), matches.unfinished())
                assertIs<MatchRequest.Accepted>(matches.request(account, id))
                assertEquals(
                    "facts",
                    database.transaction { it.queryOne("select kind from llm_runs") { row -> row.getString("kind") } },
                )
            }
        }
    }

    /** Spec 005, FR-28. The price of a deleted vacancy belongs to the same person. */
    @Test
    fun ac30_dataFromBeforeTheSignInGoToTheFirstPerson() {
        val config = emptyDatabase("from_v8")
        migrateTo("8", config)
        val vacancy = "0197a3c2-0000-7000-8000-000000000001"
        execute(
            config,
            """
            insert into vacancies (id, text, status, link_key, source_url, idempotency_key)
                values ('$vacancy', 'text', 'failed', 'example.com/1', 'https://example.com/1', '$vacancy');
            insert into llm_runs (vacancy_id, kind, model, prompt_version, calls, input_tokens, output_tokens, cost_usd,
                                  duration_ms)
                values ('$vacancy', 'facts', 'm', 'p', 1, 1, 1, 0.01, 1), (null, 'facts', 'm', 'p', 1, 1, 1, 0.02, 1);
            insert into page_loads (vacancy_id, size_bytes, duration_ms) values ('$vacancy', 1, 1), (null, 1, 1);
            insert into profile (criteria, cv) values (null, 'CV');
            """,
        )
        Database(config).use { database ->
            database.migrate()
            runBlocking {
                val accounts = AccountStore(database)
                val first = accounts.signIn("google-1").account
                val second = accounts.signIn("google-2").account
                val applications = ApplicationStore(database)
                assertEquals(listOf(vacancy), applications.all(first).map { it.id })
                assertEquals(emptyList(), applications.all(second))
                assertEquals("CV" to null, ProfileStore(database).run { find(first)?.cv to find(second)?.cv })
                for (table in listOf("llm_runs", "page_loads")) {
                    val sql = "select count(*) from $table where account_id = ?"
                    assertEquals(2, database.transaction { it.queryOne(sql, first) { row -> row.getInt(1) } }, table)
                }
                assertEquals(first, accounts.signIn("google-1").account)
            }
        }
    }

    @Test
    fun v9_emptyDatabaseHasNobody() {
        val config = emptyDatabase("from_nothing")
        Database(config).use { database ->
            database.migrate()
            runBlocking { assertEquals(emptyList(), AccountStore(database).all()) }
        }
    }

    private fun emptyDatabase(name: String): DatabaseConfig {
        execute(TestDatabase.config, "create database $name")
        return with(
            TestDatabase.config,
        ) { DatabaseConfig(url.replace(Regex("/[^/?]+(?=\\?|$)"), "/$name"), user, password) }
    }

    private fun migrateTo(version: String, config: DatabaseConfig) {
        Flyway
            .configure()
            .dataSource(config.url, config.user, config.password)
            .target(version)
            .load()
            .migrate()
    }

    private fun execute(config: DatabaseConfig, sql: String) =
        DriverManager.getConnection(config.url, config.user, config.password).use { connection ->
            connection.createStatement().use { it.execute(sql) }
        }
}

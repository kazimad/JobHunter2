package com.jobhunter2.server.db

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.server.DatabaseConfig
import org.testcontainers.postgresql.PostgreSQLContainer
import java.io.File

/** One real PostgreSQL for all tests, the same version and options as in `compose.yaml`. Docker must be running. */
object TestDatabase {
    private val compose = File(System.getProperty("compose.file")).readText()

    private val container =
        PostgreSQLContainer(Regex("image: (postgres:\\S+)").find(compose)!!.groupValues[1])
            .withCommand(
                *Regex(
                    "command: \\[(.+)]",
                ).find(compose)!!.groupValues[1].split(", ").map { it.trim('"') }.toTypedArray(),
            ).apply { start() }

    val config = DatabaseConfig(container.jdbcUrl, container.username, container.password)
    val database = Database(config).apply { migrate() }

    /** For tests that count rows or money. */
    suspend fun clean() {
        database.transaction { connection ->
            connection.update(
                "truncate vacancies, llm_runs, facts, verdicts, cv_matches, page_loads, status_changes, profile",
            )
        }
    }

    /** Without touching the verdicts, unlike `PUT /profile`. All tests share one profile, so each of them begins with this. */
    suspend fun setProfile(criteria: Criteria?, cv: String? = null) {
        database.transaction { connection ->
            connection.update("delete from profile")
            if (criteria != null || cv != null) {
                connection.update(
                    "insert into profile (criteria, cv) values (?::jsonb, ?)",
                    criteria?.let { dbJson.encodeToString(it) },
                    cv,
                )
            }
        }
    }

    /** What the database itself wrote to its log. */
    val logs: String get() = container.logs
}

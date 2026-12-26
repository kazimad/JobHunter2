package com.jobhunter2.server.db

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.server.DatabaseConfig
import org.testcontainers.postgresql.PostgreSQLContainer
import java.io.File
import java.util.UUID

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

    /** The person of most tests. [setProfile] creates the account. */
    val account: UUID = UUID.fromString("0197a3c2-0000-7000-8000-00000000000a")

    /** Another person, for the tests of the border between two of them. */
    val stranger: UUID = UUID.fromString("0197a3c2-0000-7000-8000-00000000000b")

    /** For tests that count rows or money. */
    suspend fun clean() {
        database.transaction { it.update("truncate accounts, llm_runs cascade") }
    }

    /** An account and a session of it, as after a sign-in. */
    suspend fun signIn(account: UUID, key: SessionKey) {
        database.transaction { connection ->
            connection.update(
                "insert into accounts (id, google_sub) values (?, ?) on conflict do nothing",
                account,
                "google-$account",
            )
            connection.update(
                """
                insert into sessions (hash, account_id) values (?, ?)
                on conflict (hash) do update set account_id = excluded.account_id, last_used_at = now(), ends_at = null
                """,
                key.hash,
                account,
            )
        }
    }

    /** Without touching the verdicts, unlike `PUT /profile`. All tests share one profile, so each of them begins with this. */
    suspend fun setProfile(criteria: Criteria?, cv: String? = null, account: UUID = this.account) {
        database.transaction { connection ->
            connection.update(
                "insert into accounts (id, google_sub) values (?, ?) on conflict do nothing",
                account,
                "google-$account",
            )
            connection.update("delete from profile where account_id = ?", account)
            if (criteria != null || cv != null) {
                connection.update(
                    "insert into profile (account_id, criteria, cv) values (?, ?::jsonb, ?)",
                    account,
                    criteria?.let { dbJson.encodeToString(it) },
                    cv,
                )
            }
        }
    }

    /** What the database itself wrote to its log. */
    val logs: String get() = container.logs
}

/** What the person of most tests does. */
internal suspend fun VacancyStore.create(text: String) = create(TestDatabase.account, text)

internal suspend fun VacancyStore.find(id: UUID) = find(TestDatabase.account, id)

internal suspend fun VacancyStore.replaceText(id: UUID, text: String) = replaceText(TestDatabase.account, id, text)

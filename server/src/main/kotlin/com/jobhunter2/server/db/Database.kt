package com.jobhunter2.server.db

import com.jobhunter2.server.DatabaseConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import java.sql.Connection
import java.sql.SQLException

/** Connections to PostgreSQL. The constructor waits for the database and throws if it does not answer. */
class Database(
    config: DatabaseConfig,
) : AutoCloseable {
    private val pool =
        HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = config.url
                username = config.user
                password = config.password
                isAutoCommit = false
                maximumPoolSize = MAX_CONNECTIONS
                connectionTimeout = CONNECTION_TIMEOUT_MS
                initializationFailTimeout = START_TIMEOUT_MS
                // The detail of an error quotes the row, and the row holds the vacancy text (FR-16).
                addDataSourceProperty("logServerErrorDetail", "false")
            },
        )

    /** Brings the tables to the last version. Applied migrations are skipped. */
    fun migrate() {
        Flyway
            .configure()
            .dataSource(pool)
            .load()
            .migrate()
    }

    /** All or nothing: an exception in [action] undoes everything that it wrote. */
    suspend fun <T> transaction(action: (Connection) -> T): T =
        withContext(Dispatchers.IO) {
            pool.connection.use { connection ->
                try {
                    action(connection).also { connection.commit() }
                } catch (e: Throwable) {
                    // On a broken connection the rollback fails too. The first error is the one that matters.
                    runCatching { connection.rollback() }.onFailure(e::addSuppressed)
                    throw e
                }
            }
        }

    suspend fun isReady(): Boolean =
        try {
            transaction { it.isValid(VALIDATION_TIMEOUT_S) }
        } catch (_: SQLException) {
            false
        }

    override fun close() = pool.close()

    private companion object {
        const val MAX_CONNECTIONS = 5
        const val CONNECTION_TIMEOUT_MS = 5_000L
        const val START_TIMEOUT_MS = 15_000L
        const val VALIDATION_TIMEOUT_S = 2
    }
}

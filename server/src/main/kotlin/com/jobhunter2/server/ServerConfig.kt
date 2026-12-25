package com.jobhunter2.server

import com.jobhunter2.analysis.Criteria
import kotlinx.serialization.json.Json

/** All settings come from environment variables. A wrong value stops the start: it is better than a server that half works. */
data class ServerConfig(
    val host: String,
    val port: Int,
    val database: DatabaseConfig,
    /** One user has one set of criteria until the profile appears (T23). */
    val criteria: Criteria,
) {
    companion object {
        /** Only this computer can connect by default. In Docker set `HOST=0.0.0.0`. */
        private const val DEFAULT_HOST = "127.0.0.1"
        private const val DEFAULT_PORT = 8080

        fun from(environment: Map<String, String>): ServerConfig {
            val settings = environment.mapValues { it.value.trim() }.filterValues { it.isNotEmpty() }

            fun required(name: String) = settings[name] ?: throw ConfigException(name, "set")

            return ServerConfig(
                host = settings["HOST"] ?: DEFAULT_HOST,
                port = settings["PORT"]?.let(::readPort) ?: DEFAULT_PORT,
                database =
                    DatabaseConfig(
                        url = readDatabaseUrl(required("DATABASE_URL")),
                        user = required("DATABASE_USER"),
                        password = required("DATABASE_PASSWORD"),
                    ),
                criteria = readCriteria(required("CRITERIA")),
            )
        }

        private fun readPort(value: String): Int =
            value.toIntOrNull()?.takeIf { it in 1..65_535 } ?: throw ConfigException("PORT", "a number from 1 to 65535")

        private fun readDatabaseUrl(value: String): String =
            value.takeIf { it.startsWith("jdbc:postgresql://") }
                ?: throw ConfigException("DATABASE_URL", "an address that starts with jdbc:postgresql://")

        /** An unknown key is an error too: a typo in a name would silently switch a criterion off. */
        private fun readCriteria(value: String): Criteria =
            try {
                Json.decodeFromString(value)
            } catch (_: IllegalArgumentException) {
                throw ConfigException("CRITERIA", "JSON like in evals/synthetic/criteria.json")
            }
    }
}

class DatabaseConfig(
    val url: String,
    val user: String,
    val password: String,
) {
    /** Not a data class: its `toString` would print the password. */
    override fun toString() = "DatabaseConfig"
}

/** Names the variable but not its value: some variables hold secrets. */
class ConfigException(
    name: String,
    expected: String,
) : Exception("Environment variable $name must be $expected")

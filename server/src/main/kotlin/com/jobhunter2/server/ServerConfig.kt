package com.jobhunter2.server

import com.jobhunter2.analysis.Criteria
import kotlinx.serialization.json.Json
import java.math.BigDecimal

/** All settings come from environment variables. A wrong value stops the start: it is better than a server that half works. */
data class ServerConfig(
    val host: String,
    val port: Int,
    val database: DatabaseConfig,
    val accessToken: AccessToken,
    /** What all analyses of one UTC day may cost (FR-20). Zero stops them. */
    val dailyLimitUsd: BigDecimal,
    /** One user has one set of criteria until the profile appears (T23). */
    val criteria: Criteria,
) {
    companion object {
        /** Only this computer can connect by default. In Docker set `HOST=0.0.0.0`. */
        private const val DEFAULT_HOST = "127.0.0.1"
        private const val DEFAULT_PORT = 8080
        private val DEFAULT_DAILY_LIMIT_USD = BigDecimal("1")

        /** The characters that HTTP allows in such a token. `openssl rand -hex 32` makes 64 of them. */
        private val TOKEN = Regex("[A-Za-z0-9._~+/=-]{32,}")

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
                accessToken = readToken(required("ACCESS_TOKEN")),
                dailyLimitUsd = settings["DAILY_LIMIT_USD"]?.let(::readLimit) ?: DEFAULT_DAILY_LIMIT_USD,
                criteria = readCriteria(required("CRITERIA")),
            )
        }

        private fun readPort(value: String): Int =
            value.toIntOrNull()?.takeIf { it in 1..65_535 } ?: throw ConfigException("PORT", "a number from 1 to 65535")

        private fun readDatabaseUrl(value: String): String =
            value.takeIf { it.startsWith("jdbc:postgresql://") }
                ?: throw ConfigException("DATABASE_URL", "an address that starts with jdbc:postgresql://")

        private fun readToken(value: String): AccessToken =
            value.takeIf(TOKEN::matches)?.let(::AccessToken)
                ?: throw ConfigException("ACCESS_TOKEN", "at least 32 characters: letters, digits and . _ ~ + / = -")

        private fun readLimit(value: String): BigDecimal =
            value.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }
                ?: throw ConfigException("DAILY_LIMIT_USD", "a number of dollars, 0 or more")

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

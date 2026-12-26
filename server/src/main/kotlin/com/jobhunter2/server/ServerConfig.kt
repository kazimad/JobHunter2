package com.jobhunter2.server

import com.jobhunter2.server.db.DailyLimits
import java.math.BigDecimal

/** All settings come from environment variables. A wrong value stops the start: it is better than a server that half works. */
data class ServerConfig(
    val host: String,
    val port: Int,
    val database: DatabaseConfig,
    /** The number of our app in Google. A token for another app does not let anybody in (spec 005, FR-2). */
    val googleClientId: String,
    val invited: Invited,
    val limits: DailyLimits,
) {
    companion object {
        /** Only this computer can connect by default. In Docker set `HOST=0.0.0.0`. */
        private const val DEFAULT_HOST = "127.0.0.1"
        private const val DEFAULT_PORT = 8080
        private val DEFAULT_DAILY_LIMIT_USD = BigDecimal("1")

        /** Only against a mistake in typing: Google knows better what an address is. */
        private val EMAIL = Regex("[^@\\s]+@[^@\\s]+")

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
                googleClientId = readClientId(required("GOOGLE_CLIENT_ID")),
                invited = readInvited(required("INVITED_EMAILS")),
                limits = readLimits(settings),
            )
        }

        private fun readPort(value: String): Int =
            value.toIntOrNull()?.takeIf { it in 1..65_535 } ?: throw ConfigException("PORT", "a number from 1 to 65535")

        private fun readDatabaseUrl(value: String): String =
            value.takeIf { it.startsWith("jdbc:postgresql://") }
                ?: throw ConfigException("DATABASE_URL", "an address that starts with jdbc:postgresql://")

        private fun readClientId(value: String): String =
            value.takeIf { it.endsWith(".apps.googleusercontent.com") && ' ' !in it }
                ?: throw ConfigException("GOOGLE_CLIENT_ID", "a client id that ends with .apps.googleusercontent.com")

        private fun readInvited(value: String): Invited {
            val emails = value.split(',').map { it.trim() }
            if (!emails.all(EMAIL::matches)) {
                throw ConfigException("INVITED_EMAILS", "addresses of mail with commas between them")
            }
            return Invited(emails)
        }

        private fun readLimits(settings: Map<String, String>): DailyLimits {
            fun read(name: String) =
                settings[name]?.let { value ->
                    value.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }
                        ?: throw ConfigException(name, "a number of dollars, 0 or more")
                }
            val together = read("DAILY_LIMIT_USD") ?: DEFAULT_DAILY_LIMIT_USD
            // Without its own number one person can spend everything (spec 005, FR-25).
            return DailyLimits(together, read("DAILY_LIMIT_PER_PERSON_USD") ?: together)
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

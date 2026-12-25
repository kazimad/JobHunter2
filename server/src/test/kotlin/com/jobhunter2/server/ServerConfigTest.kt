package com.jobhunter2.server

import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerConfigTest {
    private val url = "jdbc:postgresql://localhost:5432/jobhunter2"
    private val criteria =
        """{"work_modes":["remote"],"contracts":["b2b"],"polish":"none","english":"b2","max_hours_per_week":20}"""
    private val token = "123456789-token-secret._~+/=AZaz"
    private val required =
        mapOf(
            "DATABASE_URL" to url,
            "DATABASE_USER" to "me",
            "DATABASE_PASSWORD" to "secret",
            "CRITERIA" to criteria,
            "ACCESS_TOKEN" to token,
        )

    @Test
    fun withoutVariablesOnlyThisComputerCanConnect() {
        val config = ServerConfig.from(required)
        assertEquals("127.0.0.1" to 8080, config.host to config.port)
        assertEquals(listOf(url, "me", "secret"), with(config.database) { listOf(this.url, user, password) })
    }

    @Test
    fun variablesReplaceDefaults() {
        val config = ServerConfig.from(required + mapOf("HOST" to "0.0.0.0", "PORT" to " 9000 "))
        assertEquals("0.0.0.0" to 9000, config.host to config.port)

        val empty = ServerConfig.from(required + mapOf("HOST" to "", "PORT" to " "))
        assertEquals("127.0.0.1" to 8080, empty.host to empty.port)
    }

    @Test
    fun wrongPortStopsTheStart() {
        for (port in listOf("abc", "0", "65536", "-1", "80.5")) {
            assertRejected("PORT must be a number from 1 to 65535", required + ("PORT" to port))
        }
    }

    @Test
    fun wrongCriteriaStopTheStart() {
        assertEquals(20.0, ServerConfig.from(required).criteria.maxHoursPerWeek)
        val typo = criteria.replace("max_hours_per_week", "max_hours")
        for (value in listOf("remote", "{}", criteria.replace("b2b", "b2c"), typo)) {
            assertRejected(
                "CRITERIA must be JSON like in evals/synthetic/criteria.json",
                required + ("CRITERIA" to value),
            )
        }
    }

    @Test
    fun dailyLimitIsOneDollarOrTheGivenNumber() {
        assertEquals(BigDecimal("1"), ServerConfig.from(required).dailyLimitUsd)
        for (limit in listOf("0", "0.50", "12")) {
            assertEquals(BigDecimal(limit), ServerConfig.from(required + ("DAILY_LIMIT_USD" to limit)).dailyLimitUsd)
        }
        for (limit in listOf("-1", "1,5", "NaN", "$2", "no")) {
            assertRejected(
                "DAILY_LIMIT_USD must be a number of dollars, 0 or more",
                required + ("DAILY_LIMIT_USD" to limit),
            )
        }
    }

    @Test
    fun weakTokenStopsTheStart() {
        assertTrue(ServerConfig.from(required).accessToken.matches("Bearer $token"))
        for (value in listOf(token.drop(1), "short", "two words ".repeat(5), "ż".repeat(40))) {
            assertRejected(
                "ACCESS_TOKEN must be at least 32 characters: letters, digits and . _ ~ + / = -",
                required + ("ACCESS_TOKEN" to value),
            )
        }
    }

    @Test
    fun variablesWithoutADefaultAreRequired() {
        for (name in required.keys) {
            assertRejected("$name must be set", required - name)
            assertRejected("$name must be set", required + (name to " "))
        }
        assertRejected(
            "DATABASE_URL must be an address that starts with jdbc:postgresql://",
            required + ("DATABASE_URL" to "postgres://me:secret@host/db"),
        )
    }

    @Test
    fun secretsAreNotPrinted() = assertFalse("secret" in ServerConfig.from(required).toString())

    /** The message names the variable, but does not show its value. */
    private fun assertRejected(reason: String, environment: Map<String, String>) {
        val error = assertFailsWith<ConfigException> { ServerConfig.from(environment) }
        assertEquals("Environment variable $reason", error.message)
    }
}

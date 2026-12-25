package com.jobhunter2.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ServerConfigTest {
    private val url = "jdbc:postgresql://localhost:5432/jobhunter2"
    private val criteria =
        """{"work_modes":["remote"],"contracts":["b2b"],"polish":"none","english":"b2","max_hours_per_week":20}"""
    private val required =
        mapOf("DATABASE_URL" to url, "DATABASE_USER" to "me", "DATABASE_PASSWORD" to "secret", "CRITERIA" to criteria)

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
    fun passwordIsNotPrinted() = assertFalse("secret" in ServerConfig.from(required).toString())

    /** The message names the variable, but does not show its value. */
    private fun assertRejected(reason: String, environment: Map<String, String>) {
        val error = assertFailsWith<ConfigException> { ServerConfig.from(environment) }
        assertEquals("Environment variable $reason", error.message)
    }
}

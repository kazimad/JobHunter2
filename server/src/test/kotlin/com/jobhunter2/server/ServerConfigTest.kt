package com.jobhunter2.server

import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerConfigTest {
    private val url = "jdbc:postgresql://localhost:5432/jobhunter2"
    private val required =
        mapOf(
            "DATABASE_URL" to url,
            "DATABASE_USER" to "me",
            "DATABASE_PASSWORD" to "secret password",
            "GOOGLE_CLIENT_ID" to "1-secret.apps.googleusercontent.com",
            "INVITED_EMAILS" to "Name@Example.com, secret@example.com",
        )

    @Test
    fun withoutVariablesOnlyThisComputerCanConnect() {
        val config = ServerConfig.from(required)
        assertEquals("127.0.0.1" to 8080, config.host to config.port)
        assertEquals(listOf(url, "me", "secret password"), with(config.database) { listOf(this.url, user, password) })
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
    fun dailyLimitIsOneDollarOrTheGivenNumber() {
        assertEquals(BigDecimal("1"), ServerConfig.from(required).limits.together)
        for (limit in listOf("0", "0.50", "12")) {
            assertEquals(BigDecimal(limit), ServerConfig.from(required + ("DAILY_LIMIT_USD" to limit)).limits.together)
        }
        for (name in listOf("DAILY_LIMIT_USD", "DAILY_LIMIT_PER_PERSON_USD")) {
            for (limit in listOf("-1", "1,5", "NaN", "$2", "no")) {
                assertRejected("$name must be a number of dollars, 0 or more", required + (name to limit))
            }
        }
    }

    /** Spec 005, AC-28. */
    @Test
    fun ac28_withoutTheLimitOfAPersonTheCommonOneCounts() {
        val common = required + ("DAILY_LIMIT_USD" to "3")
        assertEquals(BigDecimal("3"), ServerConfig.from(common).limits.perPerson)
        val limits = ServerConfig.from(common + ("DAILY_LIMIT_PER_PERSON_USD" to "0.5")).limits
        assertEquals(BigDecimal("3") to BigDecimal("0.5"), limits.together to limits.perPerson)
    }

    @Test
    fun ac7_ac8_invitedAddresses() {
        val invited = ServerConfig.from(required).invited
        assertTrue(listOf("name@example.com", "NAME@EXAMPLE.COM", "secret@example.com").all { it in invited })
        assertFalse(
            listOf("other@example.com", "example.com", "", "Name@Example.com, secret@example.com").any {
                it in
                    invited
            },
        )
        for (value in listOf(",", "name@example.com,", "name", "a@b@c", "name@example.com second@example.com")) {
            assertRejected(
                "INVITED_EMAILS must be addresses of mail with commas between them",
                required + ("INVITED_EMAILS" to value),
            )
        }
    }

    @Test
    fun wrongClientIdStopsTheStart() {
        for (value in listOf("1-secret", "1.apps.googleusercontent.com 2.apps.googleusercontent.com")) {
            assertRejected(
                "GOOGLE_CLIENT_ID must be a client id that ends with .apps.googleusercontent.com",
                required + ("GOOGLE_CLIENT_ID" to value),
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
    fun secretsAreNotPrinted() =
        with(ServerConfig.from(required).toString()) {
            assertFalse("example.com" in this, this)
            assertFalse("password" in this, this)
        }

    /** The message names the variable, but does not show its value. */
    private fun assertRejected(reason: String, environment: Map<String, String>) {
        val error = assertFailsWith<ConfigException> { ServerConfig.from(environment) }
        assertEquals("Environment variable $reason", error.message)
    }
}

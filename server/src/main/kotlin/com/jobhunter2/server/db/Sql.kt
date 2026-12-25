package com.jobhunter2.server.db

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

/** Defaults are written too: a query by hand then sees `not_stated` instead of nothing. */
internal val dbJson =
    Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

internal fun Connection.update(sql: String, vararg parameters: Any?): Int =
    prepare(sql, parameters).use { it.executeUpdate() }

internal fun <T> Connection.query(sql: String, vararg parameters: Any?, read: (ResultSet) -> T): List<T> =
    prepare(sql, parameters).use { statement ->
        statement.executeQuery().use { rows -> buildList { while (rows.next()) add(read(rows)) } }
    }

internal fun <T> Connection.queryOne(sql: String, vararg parameters: Any?, read: (ResultSet) -> T): T? =
    query(sql, *parameters, read = read).firstOrNull()

private fun Connection.prepare(sql: String, parameters: Array<out Any?>): PreparedStatement =
    prepareStatement(sql.trimIndent()).apply {
        parameters.forEachIndexed { index, value -> setObject(index + 1, value) }
    }

internal fun ResultSet.getUuid(column: String): UUID = getObject(column, UUID::class.java)

internal fun ResultSet.getInstant(column: String): Instant? =
    getObject(column, OffsetDateTime::class.java)?.toInstant()?.toKotlinInstant()

/** The opposite of `wireName`. */
internal inline fun <reified T : Enum<T>> ResultSet.getEnum(column: String): T? =
    getString(column)?.let { dbJson.decodeFromJsonElement(JsonPrimitive(it)) }

/**
 * Locks that live until the end of the transaction. Everybody who needs both takes [PROFILE] first and rows after it,
 * otherwise two transactions could wait for each other.
 */
internal enum class Lock {
    /** Checks of the daily limit go one after another. */
    LIMIT,

    /** A verdict and the criteria that gave it change together (spec 004, FR-8). */
    PROFILE,
    ;

    val number = ordinal + 1L

    /** Waits for everybody. */
    fun take(connection: Connection) {
        connection.query("select pg_advisory_xact_lock(?)", number) {}
    }

    /** Waits only for [take]. */
    fun share(connection: Connection) {
        connection.query("select pg_advisory_xact_lock_shared(?)", number) {}
    }
}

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

/** Checks of the daily limit go one after another. The lock lives until the end of the transaction. */
internal const val LIMIT_LOCK = 1L

/**
 * A verdict and the criteria that gave it change together (spec 004, FR-8). One of the two locks lives until the end of the
 * transaction. Everybody who needs other rows too takes this lock first, otherwise two transactions could wait for each other.
 * The row of the account stands for the profile, because the very first criteria have no row of their own.
 */
internal fun Connection.holdProfile(account: UUID) {
    query("select 1 from accounts where id = ? for no key update", account) { }
}

/** Waits only for [holdProfile]. */
internal fun Connection.shareProfile(account: UUID) {
    query("select 1 from accounts where id = ? for share", account) { }
}

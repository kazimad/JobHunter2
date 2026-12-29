package com.jobhunter2.app.outbox

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey

/** Why a vacancy is still on the phone. The names are in the database, so two of them still speak about the old token. */
enum class OutgoingStatus(
    /** The app sends it again without the user (spec 002, FR-3). */
    val isAutomatic: Boolean,
) {
    NEW(true),
    NO_NETWORK(true),
    SERVER_SILENT(true),

    /** Nobody has signed in. */
    NOT_CONNECTED(true),

    /** The session has ended. */
    WRONG_TOKEN(true),
    LIMIT_REACHED(false),
    TEXT_TOO_SHORT(false),
    TEXT_TOO_LONG(false),
    APP_OUTDATED(false),
    UNKNOWN(false),
    SENT(false),
    ;

    /** Only another text can help. */
    val needsAnotherText get() = this == TEXT_TOO_SHORT || this == TEXT_TOO_LONG
}

/** A vacancy on its way to the server. */
@Entity(tableName = "outgoing")
data class Outgoing(
    /** Goes to the server as `Idempotency-Key`, so a repeated sending is still one vacancy. */
    @PrimaryKey val key: String,
    /** Exactly what the user shared. Empty after the server has accepted it. */
    val text: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val status: OutgoingStatus = OutgoingStatus.NEW,
    /** Finds an unknown error in the logs of the server. */
    @ColumnInfo(name = "request_id") val requestId: String? = null,
    /** An open screen finds its analysis by this id, even if the text was sent while the app was closed. */
    @ColumnInfo(name = "vacancy_id") val vacancyId: String? = null,
    /** Only for [OutgoingStatus.LIMIT_REACHED]: when the limit opens again (spec 005, FR-26). */
    @ColumnInfo(name = "opens_at") val opensAt: Long? = null,
) {
    /** A text of a vacancy must not get into a log by accident. */
    override fun toString() = "Outgoing($key, $status)"
}

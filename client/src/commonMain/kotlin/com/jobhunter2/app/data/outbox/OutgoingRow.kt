package com.jobhunter2.app.data.outbox

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.jobhunter2.app.domain.outbox.Outgoing
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import kotlin.time.Instant

/** [Outgoing] in the database. */
@Entity(tableName = "outgoing")
data class OutgoingRow(
    @PrimaryKey val key: String,
    val text: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val status: OutgoingStatus = OutgoingStatus.NEW,
    @ColumnInfo(name = "request_id") val requestId: String? = null,
    @ColumnInfo(name = "vacancy_id") val vacancyId: String? = null,
    @ColumnInfo(name = "opens_at") val opensAt: Long? = null,
) {
    /** A text of a vacancy must not get into a log by accident. */
    override fun toString() = "OutgoingRow($key, $status)"

    fun toOutgoing() =
        Outgoing(
            key = key,
            text = text,
            createdAt = Instant.fromEpochMilliseconds(createdAt),
            status = status,
            requestId = requestId,
            vacancyId = vacancyId,
            opensAt = opensAt?.let(Instant::fromEpochMilliseconds),
        )
}

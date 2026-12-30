package com.jobhunter2.app.data.outbox

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface OutgoingDao {
    @Insert
    suspend fun insert(outgoing: OutgoingRow)

    /** Does nothing when the user has deleted the row. */
    @Update
    suspend fun update(outgoing: OutgoingRow)

    @Query("delete from outgoing where `key` = :key")
    suspend fun delete(key: String)

    @Transaction
    suspend fun replace(key: String, outgoing: OutgoingRow) {
        delete(key)
        insert(outgoing)
    }

    @Query("delete from outgoing where status = 'SENT' and created_at < :time")
    suspend fun deleteSentBefore(time: Long)

    @Query("select * from outgoing where `key` = :key")
    suspend fun find(key: String): OutgoingRow?

    @Query("select * from outgoing where `key` = :key")
    fun watch(key: String): Flow<OutgoingRow?>

    /** The oldest first, so the server gets them in the order of the user. */
    @Query("select * from outgoing where status != 'SENT' order by created_at, rowid")
    suspend fun unsent(): List<OutgoingRow>

    @Query("select * from outgoing where status != 'SENT' order by created_at desc, rowid desc")
    fun watchUnsent(): Flow<List<OutgoingRow>>
}

package com.jobhunter2.app.data.storage

import androidx.room3.AutoMigration
import androidx.room3.ColumnTypeConverters
import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.useWriterConnection
import com.jobhunter2.app.data.outbox.OutgoingDao
import com.jobhunter2.app.data.outbox.OutgoingRow

/** What the server does not have yet, and a copy of what it has: the app must work without a network (spec 003, FR-25). */
@Database(
    entities = [
        OutgoingRow::class,
        SavedApplicationRow::class,
        SavedAnalysis::class,
        PendingChange::class,
        ListRefresh::class,
    ],
    version = 4,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
    ],
)
@ColumnTypeConverters(JsonConverters::class)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun outgoing(): OutgoingDao

    abstract fun applications(): ApplicationDao
}

/** Room writes the actual ones. Without reflection there is no other way to create the database on iOS. */
@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}

/**
 * Deletes everything, also from the files. Without the second step deleted rows stay in the journal of SQLite until something
 * overwrites them (spec 004, AC-26).
 */
suspend fun AppDatabase.clear() {
    clearAllTables()
    useWriterConnection { connection ->
        connection.usePrepared("pragma wal_checkpoint(truncate)") { it.step() }
    }
}

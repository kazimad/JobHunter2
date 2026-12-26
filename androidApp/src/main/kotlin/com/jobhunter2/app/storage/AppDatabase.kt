package com.jobhunter2.app.storage

import androidx.room3.AutoMigration
import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.RoomDatabase
import com.jobhunter2.app.outbox.Outgoing
import com.jobhunter2.app.outbox.OutgoingDao

/** What the server does not have yet, and a copy of what it has: the app must work without a network (spec 003, FR-25). */
@Database(
    entities = [
        Outgoing::class,
        SavedApplication::class,
        SavedAnalysis::class,
        PendingChange::class,
        ListRefresh::class,
    ],
    version = 3,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
@ColumnTypeConverters(JsonConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun outgoing(): OutgoingDao

    abstract fun applications(): ApplicationDao
}

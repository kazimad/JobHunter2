package com.jobhunter2.app.outbox

import androidx.room3.Database
import androidx.room3.RoomDatabase

/** Only what the server does not have yet. The copy of the list for work without a network comes with T29. */
@Database(entities = [Outgoing::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun outgoing(): OutgoingDao
}

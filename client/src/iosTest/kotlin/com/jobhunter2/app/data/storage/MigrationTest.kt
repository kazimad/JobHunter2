package com.jobhunter2.app.data.storage

import androidx.room3.Room
import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.jobhunter2.app.data.outbox.OutgoingRow
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import kotlinx.coroutines.test.runTest
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.posix.getenv
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The first iPhone starts with version 4, but the next versions go the same way as on Android. */
@OptIn(ExperimentalForeignApi::class)
class MigrationTest {
    private val file = NSTemporaryDirectory() + NSUUID().UUIDString + ".db"
    private val helper =
        MigrationTestHelper(
            schemaDirectoryPath = checkNotNull(getenv("SCHEMAS")).toKString(),
            fileName = file,
            driver = BundledSQLiteDriver(),
            databaseClass = AppDatabase::class,
        )

    @AfterTest
    fun delete() {
        helper.finished()
        listOf("", "-wal", "-shm", ".lck").forEach { NSFileManager.defaultManager.removeItemAtPath(file + it, null) }
    }

    @Test
    fun `a vacancy of the first version is still there in the last one`() =
        runTest {
            helper.createDatabase(1).run {
                execSQL("insert into outgoing (`key`, text, created_at, status) values ('a', 'Kotlin', 5, 'NEW')")
                close()
            }
            for (version in 2..4) helper.runMigrationsAndValidate(version, emptyList()).close()

            val database = Room.databaseBuilder<AppDatabase>(file).setDriver(BundledSQLiteDriver()).build()
            try {
                assertEquals(listOf(OutgoingRow("a", "Kotlin", 5)), database.outgoing().unsent())
                assertEquals(emptyList(), database.applications().all())
            } finally {
                database.close()
            }
        }
}

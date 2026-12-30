package com.jobhunter2.app.data.storage

import androidx.room3.Room
import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.app.data.outbox.OutgoingRow
import com.jobhunter2.app.data.storage.AppDatabase
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** An update of the app must not lose what only the phone has. */
class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @get:Rule
    val helper =
        MigrationTestHelper(
            instrumentation = instrumentation,
            file = context.getDatabasePath(NAME),
            driver = AndroidSQLiteDriver(),
            databaseClass = AppDatabase::class,
        )

    @Before
    @After
    fun delete() {
        context.deleteDatabase(NAME)
    }

    @Test
    fun aVacancyOfTheFirstVersionIsStillThere() =
        runBlocking {
            helper.createDatabase(1).run {
                execSQL("insert into outgoing (`key`, text, created_at, status) values ('a', 'Kotlin', 5, 'NEW')")
                close()
            }
            for (version in 2..4) helper.runMigrationsAndValidate(version, emptyList()).close()

            open { database ->
                assertEquals(listOf(OutgoingRow("a", "Kotlin", 5)), database.outgoing().unsent())
            }
        }

    @Test
    fun theListAndTheChangesOfTheSecondVersionAreStillThere() =
        runBlocking {
            helper.createDatabase(2).run {
                execSQL("insert into applications (id, summary, is_outdated) values ('v1', '$SUMMARY', 0)")
                execSQL("insert into changes (application_id, patch) values ('v1', '{\"status\":\"applied\"}')")
                execSQL("insert into list_refresh (time, id) values (7, 0)")
                close()
            }

            // Here Room makes all the steps itself, as after an update.
            open { database ->
                val row = database.applications().all().single()
                assertEquals(Json.decodeFromString<ApplicationSummary>(SUMMARY), row.summary)
                assertFalse(row.isOutdated)
                assertNull(row.remindedOn)
                val change = database.applications().changes().single()
                assertEquals("v1" to ApplicationStatus.APPLIED, change.applicationId to change.patch?.status)
            }
        }

    private suspend fun open(check: suspend (AppDatabase) -> Unit) {
        // The same builder as in the app.
        val database = Room.databaseBuilder<AppDatabase>(context, NAME).build()
        try {
            check(database)
        } finally {
            database.close()
        }
    }

    private companion object {
        const val NAME = "migration-test.db"
        const val SUMMARY =
            """{"id":"v1","application":{"status":"deciding","status_changed_at":"2026-12-20T10:00:00Z"},""" +
                """"vacancy":{"status":"processing","created_at":"2026-12-20T10:00:00Z"}}"""
    }
}

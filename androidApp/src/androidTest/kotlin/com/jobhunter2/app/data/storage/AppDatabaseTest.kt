package com.jobhunter2.app.data.storage

import androidx.room3.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.jobhunter2.app.data.outbox.OutgoingRow
import com.jobhunter2.app.data.storage.AppDatabase
import com.jobhunter2.app.data.storage.clear
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Spec 004, AC-26. The files are real here: a table can be empty and the file can still have its rows. */
class AppDatabaseTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database = Room.databaseBuilder<AppDatabase>(context, NAME).build()
    private val screens = CoroutineScope(Dispatchers.Default)

    @After
    fun delete() {
        screens.cancel()
        database.close()
        context.deleteDatabase(NAME)
    }

    @Test
    fun nothingIsLeftInTheFiles() =
        runBlocking {
            val dao = database.outgoing()
            // As in the app, somebody reads all the time.
            dao.watchUnsent().launchIn(screens)
            repeat(200) { dao.insert(OutgoingRow("key-$it", "A secret vacancy $it ".repeat(50), it.toLong())) }
            assertTrue(isInFiles("A secret vacancy"))

            database.clear()

            assertEquals(emptyList(), dao.watchUnsent().first())
            assertFalse(isInFiles("A secret vacancy"))
        }

    private fun isInFiles(text: String): Boolean {
        val files = context.getDatabasePath(NAME).parentFile!!.listFiles { file -> file.name.startsWith(NAME) }!!
        return files.any { text in it.readBytes().toString(Charsets.ISO_8859_1) }
    }

    private companion object {
        const val NAME = "clear-test.db"
    }
}

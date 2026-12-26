package com.jobhunter2.app.storage

import androidx.room3.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.jobhunter2.app.outbox.Outgoing
import com.jobhunter2.app.outbox.OutgoingStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The queries on the real database of the phone. */
class OutgoingDaoTest {
    private val database =
        Room.inMemoryDatabaseBuilder<AppDatabase>(InstrumentationRegistry.getInstrumentation().targetContext).build()
    private val dao = database.outgoing()

    @After
    fun close() = database.close()

    @Test
    fun rowsComeInTheOrderOfTheUser() =
        runBlocking {
            val rows = listOf(Outgoing("b", "1", 10), Outgoing("a", "2", 10), Outgoing("c", "3", 5))
            rows.forEach { dao.insert(it) }
            dao.insert(Outgoing("sent", "", 1, OutgoingStatus.SENT, vacancyId = "v1"))
            assertEquals(listOf("c", "b", "a"), dao.unsent().map { it.key })
            assertEquals(listOf("a", "b", "c"), dao.watchUnsent().first().map { it.key })
        }

    @Test
    fun everyStatusAndTheLongestTextComeBack() =
        runBlocking {
            for (status in OutgoingStatus.entries) {
                val row = Outgoing(status.name, "Ż\uD83D\uDEB2\u0000\n".repeat(8_000), 1, status, "r1", "v1", 2)
                dao.insert(row)
                assertEquals(row, dao.find(status.name))
            }
        }

    @Test
    fun deletedRowDoesNotComeBackWithAnUpdate() =
        runBlocking {
            val row = Outgoing("a", "text", 1)
            dao.insert(row)
            dao.delete("a")
            dao.update(row.copy(status = OutgoingStatus.SENT))
            assertNull(dao.watch("a").first())
        }

    @Test
    fun onlyOldSentRowsAreCleaned() =
        runBlocking {
            dao.insert(Outgoing("old", "", 1, OutgoingStatus.SENT))
            dao.insert(Outgoing("new", "", 9, OutgoingStatus.SENT))
            dao.insert(Outgoing("waiting", "text", 1))
            dao.deleteSentBefore(5)
            assertEquals(listOf(null, "new", "waiting"), listOf("old", "new", "waiting").map { dao.find(it)?.key })
            dao.replace("waiting", Outgoing("corrected", "text", 10))
            assertEquals(listOf("corrected"), dao.unsent().map { it.key })
        }
}

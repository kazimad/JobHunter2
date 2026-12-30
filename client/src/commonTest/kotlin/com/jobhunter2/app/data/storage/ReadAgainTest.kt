package com.jobhunter2.app.data.storage

import com.jobhunter2.app.FakeOutgoingDao
import com.jobhunter2.app.data.outbox.OutgoingDao
import com.jobhunter2.app.data.outbox.OutgoingRow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** On an iPhone another process writes into the same database, and Room says nothing about it (spec 002, AC-46). */
@OptIn(ExperimentalCoroutinesApi::class)
class ReadAgainTest {
    /** Like Room: a query sees everything, but only this process wakes it up. */
    private class DeafDao(
        private val rows: FakeOutgoingDao,
    ) : OutgoingDao by rows {
        override fun watchUnsent() = flow { emit(rows.unsent()) }
    }

    @Test
    fun `a look at the database shows what another process has written`() =
        runTest(UnconfinedTestDispatcher()) {
            val rows = FakeOutgoingDao()
            val looks = MutableStateFlow(0)
            val seen = mutableListOf<List<OutgoingRow>>()
            backgroundScope.launch { DeafDao(rows).readAgain(looks).watchUnsent().toList(seen) }
            rows.insert(OutgoingRow("key", "text", createdAt = 0))
            assertEquals(listOf(0), seen.map { it.size })
            looks.value++
            assertEquals(listOf(0, 1), seen.map { it.size })
        }
}

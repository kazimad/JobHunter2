package com.jobhunter2.app.applications

import com.jobhunter2.app.outbox.Outgoing
import com.jobhunter2.app.outbox.OutgoingStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class ApplicationsViewModelTest {
    @Test
    fun `an unsent vacancy is known by its first line`() {
        val outgoing =
            Outgoing("k", "\n  Android Developer \nhttps://jobs.example.com", 0, OutgoingStatus.LIMIT_REACHED)
        assertEquals(UnsentRow("k", "Android Developer", OutgoingStatus.LIMIT_REACHED), unsentRow(outgoing))
        assertEquals(200, unsentRow(outgoing.copy(text = "x".repeat(40_000))).title.length)
    }
}

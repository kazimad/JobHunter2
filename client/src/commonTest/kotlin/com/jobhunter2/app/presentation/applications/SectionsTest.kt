package com.jobhunter2.app.presentation.applications

import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.app.domain.applications.SavedApplication
import com.jobhunter2.app.domain.applications.today
import com.jobhunter2.app.domain.outbox.Outgoing
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.row
import com.jobhunter2.app.time
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

/** Spec 003, FR-17. */
class SectionsTest {
    private val today = LocalDate(2026, 12, 25)

    @Test
    fun `ac26 every application is in one section and in the right place`() {
        val saved =
            listOf(
                row("deciding old", createdAt = "2026-12-20T10:00:00Z"),
                row("deciding new", createdAt = "2026-12-24T10:00:00Z"),
                row("deciding later", createdAt = "2026-12-22T10:00:00Z", step = "2026-12-30"),
                row("deciding today", step = "2026-12-25"),
                row("applied late", ApplicationStatus.APPLIED, step = "2026-12-23"),
                row("applied later", ApplicationStatus.APPLIED, step = "2027-01-01"),
                row("interview without a date", ApplicationStatus.INTERVIEW),
                row("offer soon", ApplicationStatus.OFFER, step = "2026-12-26"),
                row("rejected first", ApplicationStatus.REJECTED, changedAt = "2026-12-01T10:00:00Z"),
                row("skipped last", ApplicationStatus.SKIPPED, changedAt = "2026-12-24T10:00:00Z"),
            ).map { SavedApplication(it.id, it) }
        val unsent = Outgoing("unsent", "text", time("2026-12-23T10:00:00Z"))
        assertEquals(
            listOf(
                SectionKind.TODAY to listOf("applied late", "deciding today"),
                SectionKind.DECIDING to listOf("deciding new", "unsent", "deciding later", "deciding old"),
                SectionKind.ACTIVE to listOf("offer soon", "applied later", "interview without a date"),
                SectionKind.FINISHED to listOf("skipped last", "rejected first"),
            ),
            sections(saved.shuffled(), listOf(unsent), today).map { (kind, rows) -> kind to rows.map { it.key } },
        )
    }

    @Test
    fun `an empty section is not there`() {
        assertEquals(emptyList(), sections(emptyList(), emptyList(), today))
        val unsent = Outgoing("unsent", "text", Instant.fromEpochMilliseconds(0))
        assertEquals(listOf(SectionKind.DECIDING), sections(emptyList(), listOf(unsent), today).map { it.kind })
    }

    @Test
    fun `an unsent vacancy is known by its first line`() {
        val outgoing =
            Outgoing(
                "k",
                "\n  Android Developer \nhttps://jobs.example.com",
                Instant.fromEpochMilliseconds(0),
                OutgoingStatus.LIMIT_REACHED,
            )
        assertEquals(
            ListRow.Unsent("k", "Android Developer", OutgoingStatus.LIMIT_REACHED, time("1970-01-01T00:00:00Z")),
            unsentRow(outgoing),
        )
        assertEquals(200, unsentRow(outgoing.copy(text = "x".repeat(40_000))).title.length)
    }
}

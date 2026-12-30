package com.jobhunter2.app.presentation.applications

import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.app.domain.applications.SavedApplication
import com.jobhunter2.app.domain.applications.today
import com.jobhunter2.app.domain.outbox.Outgoing
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** The parts of the list from top to bottom (spec 003, FR-17). */
enum class SectionKind { TODAY, DECIDING, ACTIVE, FINISHED }

data class Section(
    val kind: SectionKind,
    val rows: List<ListRow>,
)

sealed interface ListRow {
    /** The same row keeps its place on the screen when the list changes. */
    val key: String
    val createdAt: Instant

    /** A vacancy that is still on the phone. */
    data class Unsent(
        override val key: String,
        val title: String,
        val status: OutgoingStatus,
        override val createdAt: Instant,
        /** Only for [OutgoingStatus.LIMIT_REACHED]. */
        val opensAt: Instant? = null,
    ) : ListRow

    data class Saved(
        val summary: ApplicationSummary,
        val isOutdated: Boolean = false,
    ) : ListRow {
        override val key get() = summary.id
        override val createdAt get() = summary.vacancy.createdAt
    }
}

/** Every application is in the first section that suits it. Empty sections are left out. */
fun sections(saved: List<SavedApplication>, unsent: List<Outgoing>, today: LocalDate): List<Section> {
    val rows = saved.map { ListRow.Saved(it.summary, it.isOutdated) }.groupBy { it.summary.section(today) }
    val steps = compareBy<ListRow.Saved, LocalDate?>(nullsLast()) { it.summary.application.nextStepOn }
    val newest = compareByDescending<ListRow> { it.createdAt }
    return SectionKind.entries
        .map { kind ->
            val own = rows[kind].orEmpty()
            Section(
                kind,
                when (kind) {
                    SectionKind.TODAY, SectionKind.ACTIVE -> own.sortedWith(steps.then(newest))
                    SectionKind.DECIDING -> (own + unsent.map(::unsentRow)).sortedWith(newest)
                    SectionKind.FINISHED -> own.sortedByDescending { it.summary.application.statusChangedAt }
                },
            )
        }.filter { it.rows.isNotEmpty() }
}

private fun ApplicationSummary.section(today: LocalDate): SectionKind {
    val step = application.nextStepOn
    return when {
        step != null && step <= today -> SectionKind.TODAY
        application.status == ApplicationStatus.DECIDING -> SectionKind.DECIDING
        application.status.isFinal -> SectionKind.FINISHED
        else -> SectionKind.ACTIVE
    }
}

/** The server finds the real title later. Until then the first line says enough. */
internal fun unsentRow(outgoing: Outgoing) =
    ListRow.Unsent(
        key = outgoing.key,
        title =
            outgoing.text
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
                .take(200),
        status = outgoing.status,
        createdAt = outgoing.createdAt,
        opensAt = outgoing.opensAt,
    )

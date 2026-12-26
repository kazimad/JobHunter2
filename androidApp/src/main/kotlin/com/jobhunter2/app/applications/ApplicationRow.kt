package com.jobhunter2.app.applications

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancySummary
import com.jobhunter2.app.R
import com.jobhunter2.app.analysis.title
import com.jobhunter2.app.sending.title
import com.jobhunter2.app.theme.LocalPalette
import com.jobhunter2.app.ui.Hint
import com.jobhunter2.app.ui.SectionTitle
import com.jobhunter2.app.ui.dateText
import com.jobhunter2.app.ui.language
import com.jobhunter2.app.ui.webLink
import kotlinx.datetime.LocalDate

/** [onToggle] is null for a section that is always open. */
@Composable
internal fun SectionHeader(kind: SectionKind, count: Int, isOpen: Boolean, onToggle: (() -> Unit)?) {
    val place = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 8.dp)
    val state = stringResource(if (isOpen) R.string.section_is_open else R.string.section_is_closed)
    val action = stringResource(if (isOpen) R.string.section_close else R.string.section_open)
    Row(
        modifier =
            if (onToggle == null) {
                place
            } else {
                place
                    .clickable(onClickLabel = action, role = Role.Button, onClick = onToggle)
                    .semantics { stateDescription = state }
            }.semantics(mergeDescendants = true) { heading() }.padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle(stringResource(kind.title))
        Text(
            text = "$count",
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (onToggle != null) {
            Icon(
                painter = painterResource(R.drawable.ic_right),
                contentDescription = null,
                modifier = Modifier.size(20.dp).rotate(if (isOpen) -90f else 90f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The rows of one section look like one card, but every row is apart: a long list draws only what is visible. */
@Composable
internal fun ApplicationRow(row: ListRow, today: LocalDate, isFirst: Boolean, isLast: Boolean, onClick: () -> Unit) {
    val card = MaterialTheme.shapes.medium
    val none = CornerSize(0.dp)
    Surface(
        onClick = onClick,
        modifier = Modifier.semantics { role = Role.Button },
        shape =
            card.copy(
                topStart = if (isFirst) card.topStart else none,
                topEnd = if (isFirst) card.topEnd else none,
                bottomStart = if (isLast) card.bottomStart else none,
                bottomEnd = if (isLast) card.bottomEnd else none,
            ),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (row) {
                    is ListRow.Unsent -> {
                        Names(row.title, place = null)
                        Progress(R.drawable.ic_clock, stringResource(row.status.title))
                    }
                    is ListRow.Saved -> {
                        val vacancy = row.summary.vacancy
                        Names(vacancy.title ?: stringResource(R.string.analysis_no_title), vacancy.place())
                        Status(row, today)
                    }
                }
            }
            if (!isLast) HorizontalDivider()
        }
    }
}

@Composable
private fun Names(title: String, place: String?) =
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        place?.let { Hint(it) }
    }

/** Without a company the site or the date helps to recognise the vacancy (FR-2). */
@Composable
private fun VacancySummary.place(): String? {
    val site = remember(sourceUrl) { webLink(sourceUrl)?.site }
    val language = LocalResources.current.language
    return company ?: site ?: dateText(createdAt, language).takeIf { title == null }
}

@Composable
private fun Status(row: ListRow.Saved, today: LocalDate) =
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val application = row.summary.application
        if (application.status == ApplicationStatus.DECIDING) {
            Analysis(row.summary.vacancy, row.isOutdated)
        } else {
            Text(
                text = stringResource(application.status.title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        application.stepText(today)?.let { Hint(it) }
    }

@Composable
private fun Application.stepText(today: LocalDate): String? {
    val date = nextStepOn
    return when {
        date == today -> stringResource(R.string.step_today)
        date != null -> dateText(date, LocalResources.current.language)
        status == ApplicationStatus.DECIDING || status.isFinal -> null
        else -> stringResource(R.string.step_none)
    }
}

/** The words and the icon are enough without the colour (NFR-3). */
@Composable
private fun Analysis(vacancy: VacancySummary, isOutdated: Boolean) {
    val palette = LocalPalette.current
    when (vacancy.status) {
        VacancyStatus.PROCESSING -> Progress(R.drawable.ic_clock, stringResource(R.string.row_processing))
        VacancyStatus.DONE if isOutdated -> Progress(R.drawable.ic_clock, stringResource(R.string.updating))
        VacancyStatus.DONE ->
            when (vacancy.verdict) {
                Verdict.STOP -> {
                    val words = pluralStringResource(R.plurals.verdict_stop, vacancy.stopCount, vacancy.stopCount)
                    Badge(R.drawable.ic_stop, words, palette.stopSoft, palette.stop)
                }
                Verdict.CLARIFY ->
                    Badge(R.drawable.ic_ask, stringResource(R.string.verdict_clarify), palette.askSoft, palette.ask)
                Verdict.FIT ->
                    Badge(R.drawable.ic_check, stringResource(R.string.verdict_fit), palette.fitSoft, palette.fit)
                null -> Progress(R.drawable.ic_criteria, stringResource(R.string.verdict_none))
            }
        VacancyStatus.NOT_A_VACANCY ->
            Progress(R.drawable.ic_text, stringResource(R.string.analysis_not_a_vacancy))
        VacancyStatus.UNSUPPORTED_LANGUAGE ->
            Progress(R.drawable.ic_site, stringResource(R.string.analysis_unsupported_language))
        VacancyStatus.FAILED -> Progress(R.drawable.ic_warning, stringResource(R.string.analysis_failed))
        VacancyStatus.PAGE_UNAVAILABLE -> Progress(R.drawable.ic_site, stringResource(vacancy.reason.title))
    }
}

/** There is no verdict, only the state of the analysis. */
@Composable
private fun Progress(
    @DrawableRes icon: Int,
    text: String,
) = IconText(icon, text, MaterialTheme.colorScheme.onSurfaceVariant, FontWeight.Medium)

@Composable
private fun Badge(
    @DrawableRes icon: Int,
    text: String,
    background: Color,
    ink: Color,
) = Surface(color = background, shape = MaterialTheme.shapes.extraSmall) {
    IconText(
        icon,
        text,
        ink,
        FontWeight.SemiBold,
        Modifier.padding(start = 8.dp, top = 5.dp, end = 10.dp, bottom = 5.dp),
    )
}

@Composable
private fun IconText(
    @DrawableRes icon: Int,
    text: String,
    color: Color,
    weight: FontWeight,
    modifier: Modifier = Modifier,
) = Row(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(16.dp), tint = color)
    Text(text, color = color, style = MaterialTheme.typography.bodyMedium, fontWeight = weight)
}

@get:StringRes
private val SectionKind.title: Int
    get() =
        when (this) {
            SectionKind.TODAY -> R.string.section_today
            SectionKind.DECIDING -> R.string.status_deciding
            SectionKind.ACTIVE -> R.string.section_active
            SectionKind.FINISHED -> R.string.section_finished
        }

/** The words of spec 003, section 3. */
@get:StringRes
internal val ApplicationStatus.title: Int
    get() =
        when (this) {
            ApplicationStatus.DECIDING -> R.string.status_deciding
            ApplicationStatus.APPLIED -> R.string.status_applied
            ApplicationStatus.INTERVIEW -> R.string.status_interview
            ApplicationStatus.OFFER -> R.string.status_offer
            ApplicationStatus.REJECTED -> R.string.status_rejected
            ApplicationStatus.SKIPPED -> R.string.status_skipped
        }

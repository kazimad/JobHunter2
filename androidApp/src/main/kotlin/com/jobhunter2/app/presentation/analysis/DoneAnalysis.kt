package com.jobhunter2.app.presentation.analysis

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.jobhunter2.analysis.Fact
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.StopFactor
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.Vacancy
import com.jobhunter2.app.R
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.presentation.analysis.AnalysisState
import com.jobhunter2.app.presentation.analysis.FactWords
import com.jobhunter2.app.presentation.analysis.label
import com.jobhunter2.app.presentation.theme.LocalPalette
import com.jobhunter2.app.presentation.ui.Card
import com.jobhunter2.app.presentation.ui.Hint
import com.jobhunter2.app.presentation.ui.PrimaryButton
import com.jobhunter2.app.presentation.ui.SecondaryButton
import com.jobhunter2.app.presentation.ui.SectionTitle
import com.jobhunter2.app.presentation.ui.StatusText
import com.jobhunter2.app.presentation.ui.WebLink
import com.jobhunter2.app.presentation.ui.dateText
import com.jobhunter2.app.presentation.ui.dateTimeText
import com.jobhunter2.app.presentation.ui.isFontLarge
import com.jobhunter2.app.presentation.ui.language
import kotlin.time.Instant

/** The parts of a finished analysis under its [Heading], in the order of spec 003, FR-4. All words of the vacancy are plain text (FR-9). */
@Composable
internal fun DoneAnalysis(
    vacancy: Vacancy,
    state: AnalysisState,
    link: WebLink?,
    words: FactWords,
    actions: AnalysisActions,
    place: ReadingPlace,
) {
    val facts = vacancy.facts
    val match = state.cvMatch
    if (state.isOutdated) {
        // The facts and the skills do not depend on the criteria, everything else does (spec 004, FR-10).
        StatusText(stringResource(R.string.updating))
        if (state.failure == null || state.failure == ApiFailure.ServerSilent) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    } else {
        // It loses its note when the skills are ready.
        val hasSkills = match?.requirements != null
        Box(Modifier.keepsPlaceBelow(place, "verdict", hasSkills)) {
            VerdictCard(vacancy, hasSkills, actions.onCriteria)
        }
        if (facts != null) {
            vacancy.stopFactors.orEmpty().forEach { StopCard(it, facts, words) }
        }
        vacancy.questions?.takeIf { it.isNotEmpty() }?.let { Questions(it, words, actions.onCopy) }
    }
    // Why it has not started can depend on the criteria.
    if (match != null && !(state.isOutdated && match.status == MatchStatus.NOT_STARTED)) {
        Skills(match, state, actions, Modifier.keepsPlaceBelow(place, "skills", match))
    }
    if (facts != null) FactList(facts, words)
    Source(vacancy, link, actions)
}

@Composable
internal fun Heading(title: String?, company: String?, analyzedAt: Instant?, link: WebLink?) =
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title ?: stringResource(R.string.analysis_no_title),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Column {
            company?.let { Hint(it) }
            val date = analyzedAt?.let { dateText(it, LocalResources.current.language) }
            when {
                date == null -> link?.let { Hint(it.site) }
                link == null -> Hint(stringResource(R.string.source_text_added, date))
                else -> Hint(stringResource(R.string.source_link, link.site, date))
            }
        }
    }

@Composable
private fun VerdictCard(vacancy: Vacancy, hasSkills: Boolean, onCriteria: () -> Unit) {
    val palette = LocalPalette.current
    when (vacancy.verdict) {
        Verdict.STOP -> {
            val stops = vacancy.stopFactors.orEmpty().size
            Verdict(
                icon = R.drawable.ic_stop,
                title = pluralStringResource(R.plurals.verdict_stop, stops, stops),
                note = stringResource(R.string.verdict_stop_note),
                background = palette.stopSoft,
                ink = palette.stop,
            )
        }
        Verdict.CLARIFY ->
            Verdict(
                icon = R.drawable.ic_ask,
                title = stringResource(R.string.verdict_clarify),
                note = stringResource(R.string.verdict_clarify_note),
                background = palette.askSoft,
                ink = palette.ask,
            )
        Verdict.FIT ->
            Verdict(
                icon = R.drawable.ic_check,
                title = stringResource(R.string.verdict_fit),
                // The skills are on the screen then (spec 006, FR-32).
                note = if (hasSkills) null else stringResource(R.string.verdict_fit_note),
                background = palette.fitSoft,
                ink = palette.fit,
            )
        null ->
            Verdict(
                icon = R.drawable.ic_criteria,
                title = stringResource(R.string.verdict_none),
                note = stringResource(R.string.verdict_none_note),
                background = palette.surface,
                ink = palette.ink,
            ) { PrimaryButton(stringResource(R.string.verdict_none_action), onCriteria) }
    }
}

/** The words and the icon are enough without the colour (NFR-3). */
@Composable
private fun Verdict(
    @DrawableRes icon: Int,
    title: String,
    note: String?,
    background: Color,
    ink: Color,
    action: @Composable () -> Unit = {},
) = Surface(color = background, contentColor = ink, shape = MaterialTheme.shapes.large) {
    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val sign = @Composable {
            Icon(
                painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(36.dp),
            )
        }
        val words =
            @Composable {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusText(title)
                    if (note != null) Text(note, style = MaterialTheme.typography.bodyLarge)
                }
            }
        if (isFontLarge()) {
            sign()
            words()
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = if (note == null) Alignment.CenterVertically else Alignment.Top,
            ) {
                sign()
                words()
            }
        }
        action()
    }
}

@Composable
private fun StopCard(stop: StopFactor, facts: Facts, words: FactWords) =
    Card(Modifier.semantics(mergeDescendants = true) {}) {
        SectionTitle(words.field(stop.field))
        val inVacancy =
            @Composable { modifier: Modifier ->
                Labelled(stringResource(R.string.stop_in_vacancy), words.fact(facts, stop.field), modifier)
            }
        val criterion =
            @Composable { modifier: Modifier ->
                Labelled(stringResource(R.string.stop_criterion), words.criterion(stop), modifier)
            }
        if (isFontLarge()) {
            inVacancy(Modifier)
            criterion(Modifier)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                inVacancy(Modifier.weight(1f))
                criterion(Modifier.weight(1f))
            }
        }
        Proof(facts[stop.field])
    }

@Composable
private fun Labelled(label: String, value: String, modifier: Modifier) =
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Hint(label)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    }

@Composable
private fun Questions(questions: List<Field>, words: FactWords, onCopy: (List<Field>) -> Unit) =
    Section(stringResource(R.string.questions_title)) {
        questions.forEach { Text(words.question(it), style = MaterialTheme.typography.bodyLarge) }
        SecondaryButton(stringResource(R.string.questions_copy), R.drawable.ic_copy, { onCopy(questions) })
    }

@Composable
private fun FactList(facts: Facts, words: FactWords) =
    Section(stringResource(R.string.facts_title)) {
        Field.entries.forEachIndexed { index, field ->
            if (index > 0) HorizontalDivider()
            Column(
                modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val fact = facts[field]
                Hint(words.field(field))
                Text(
                    text = words.fact(facts, field),
                    color = if (fact.isStated) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Proof(fact)
            }
        }
    }

/** The quote, or a warning when the server did not find it in the text (FR-4). */
@Composable
private fun Proof(fact: Fact) {
    if (!fact.isStated) return
    val palette = LocalPalette.current
    if (!fact.isConfirmed) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(R.drawable.ic_warning),
                contentDescription = null,
                Modifier.size(16.dp),
                tint = palette.ask,
            )
            Text(
                stringResource(R.string.fact_unverified),
                color = palette.ask,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }
    Quote(fact.quote)
}

/** Words of a vacancy or of the CV, as they are there. */
@Composable
internal fun Quote(words: String) {
    val palette = LocalPalette.current
    val spoken = stringResource(R.string.fact_quote, words)
    Text(
        text = buildAnnotatedString { withStyle(SpanStyle(background = palette.mark)) { append(words) } },
        modifier = Modifier.semantics { contentDescription = spoken },
        color = palette.onMark,
        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Serif, lineHeight = 1.7.em),
    )
}

@Composable
private fun Source(vacancy: Vacancy, link: WebLink?, actions: AnalysisActions) =
    Card {
        if (vacancy.text != null) {
            SourceRow(R.drawable.ic_text, stringResource(R.string.text_read), detail = null, actions.onRead)
        }
        if (link != null) {
            HorizontalDivider()
            SourceRow(R.drawable.ic_open, stringResource(R.string.page_open), link.site) { actions.onOpen(link) }
        }
        vacancy.analyzedAt?.let {
            val time =
                dateTimeText(it, LocalResources.current.language, DateFormat.is24HourFormat(LocalContext.current))
            Hint(stringResource(R.string.source_analyzed, time))
        }
    }

@Composable
private fun SourceRow(
    @DrawableRes icon: Int,
    text: String,
    detail: String?,
    onClick: () -> Unit,
) = Row(
    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp), tint = muted)
    Column(Modifier.weight(1f)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        detail?.let { Hint(it) }
    }
    if (detail == null) {
        Icon(
            painterResource(R.drawable.ic_right),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = muted,
        )
    }
}

@Composable
internal fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(title)
        Card(content = content)
    }

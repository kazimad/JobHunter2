package com.jobhunter2.app.presentation.analysis

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.analysis.Requirement
import com.jobhunter2.api.CvMatch
import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.NoMatchReason
import com.jobhunter2.app.R
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.presentation.analysis.AnalysisIntent
import com.jobhunter2.app.presentation.analysis.AnalysisState
import com.jobhunter2.app.presentation.analysis.Words
import com.jobhunter2.app.presentation.analysis.label
import com.jobhunter2.app.presentation.theme.LocalPalette
import com.jobhunter2.app.presentation.ui.FailureMessage
import com.jobhunter2.app.presentation.ui.FoldArrow
import com.jobhunter2.app.presentation.ui.Hint
import com.jobhunter2.app.presentation.ui.PrimaryButton
import com.jobhunter2.app.presentation.ui.Revealed
import com.jobhunter2.app.presentation.ui.foldable
import com.jobhunter2.app.presentation.ui.limitText

/** The comparison with the CV (spec 006, FR-28). The app counts the answers, but it never changes or sorts them. */
@Composable
internal fun Skills(match: CvMatch, state: AnalysisState, actions: AnalysisActions, modifier: Modifier = Modifier) =
    Section(stringResource(R.string.skills_title), modifier) {
        val rows = match.requirements
        when (match.status) {
            MatchStatus.PROCESSING ->
                if (state.matchFailure == ApiFailure.ServerSilent) {
                    News(stringResource(R.string.analysis_waits))
                } else {
                    News(stringResource(R.string.skills_processing))
                    // Any other failure is at the top of the screen, and nobody asks the server any more.
                    if (state.matchFailure == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            MatchStatus.NOT_STARTED ->
                News(
                    if (match.reason == NoMatchReason.LIMIT_REACHED) {
                        limitText(match.limitOpensAt)
                    } else {
                        stringResource(match.reason.title)
                    },
                )
            MatchStatus.FAILED -> News(stringResource(R.string.skills_failed))
            MatchStatus.DONE -> Unit
        }
        if (match.outdated && rows != null) Hint(stringResource(R.string.skills_outdated))
        match.action?.let { action ->
            Revealed(state.matchFailure) {
                state.matchFailure?.let { FailureMessage(it, actions.onSignIn) }
                if (match.reason == NoMatchReason.NO_CV) {
                    PrimaryButton(stringResource(action), actions.onCv)
                } else {
                    PrimaryButton(
                        text = stringResource(action),
                        onClick = { actions.onIntent(AnalysisIntent.Compare) },
                        isBusy = state.isBusy,
                    )
                }
            }
        }
        if (rows != null) Requirements(rows, state.hasCvQuotes)
    }

/** Null is a reason that this version of the app does not know (spec 006, section 6). */
private val NoMatchReason?.title: Int
    get() =
        when (this) {
            NoMatchReason.NO_CV -> R.string.skills_no_cv
            NoMatchReason.STOP_FACTOR -> R.string.skills_stop_factor
            NoMatchReason.LIMIT_REACHED, NoMatchReason.NO_CRITERIA, NoMatchReason.NOT_REQUESTED, null,
            -> R.string.skills_not_compared
        }

@get:StringRes
private val CvMatch.action: Int?
    get() =
        when (status) {
            MatchStatus.PROCESSING -> null
            MatchStatus.NOT_STARTED ->
                if (reason == NoMatchReason.NO_CV) R.string.skills_add_cv else R.string.skills_compare
            MatchStatus.FAILED -> R.string.analysis_repeat
            MatchStatus.DONE -> R.string.skills_again.takeIf { outdated }
        }

/** TalkBack reads it when it changes: the user waits for it. */
@Composable
private fun News(text: String) =
    Text(
        text = text,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.SemiBold,
    )

/** First what the vacancy requires, the pluses are folded (FR-29, FR-30). */
@Composable
private fun Requirements(rows: List<Requirement>, hasCvQuotes: Boolean) {
    val (must, nice) = rows.partition { it.importance == Importance.MUST }
    if (rows.isEmpty()) News(stringResource(R.string.skills_no_requirements))
    if (must.isNotEmpty()) {
        val counts =
            listOf(
                R.string.skills_count_have to MatchAnswer.HAVE,
                R.string.skills_count_partial to MatchAnswer.PARTIAL,
                R.string.skills_count_missing to MatchAnswer.MISSING,
            ).map { (text, answer) -> text to must.count { it.answer == answer } }
                .filter { (_, count) -> count > 0 }
                .map { (text, count) -> stringResource(text, count) }
        News(stringResource(R.string.skills_must, counts.joinToString()))
    }
    if (nice.isNotEmpty()) {
        News(stringResource(R.string.skills_nice, nice.count { it.answer == MatchAnswer.HAVE }, nice.size))
    }
    RequirementRows(must, hasCvQuotes)
    if (nice.isNotEmpty()) {
        var isOpen by rememberSaveable { mutableStateOf(false) }
        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth().foldable(isOpen) { isOpen = !isOpen }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.skills_nice_list),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
            FoldArrow(isOpen)
        }
        if (isOpen) RequirementRows(nice, hasCvQuotes)
    }
}

@Composable
private fun RequirementRows(rows: List<Requirement>, hasCvQuotes: Boolean) =
    rows.forEach {
        // An open row stays open when the others come and go.
        key(it.vacancyQuote) {
            HorizontalDivider()
            RequirementRow(it, hasCvQuotes)
        }
    }

/** The words and the icon are enough without the colour (FR-31). */
@Composable
private fun RequirementRow(row: Requirement, hasCvQuotes: Boolean) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val look = row.answer.look()
    val hasCvWords = row.answer != MatchAnswer.MISSING
    val hasMore = hasCvWords || row.vacancyPhrase != null
    val place = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    Column(
        modifier =
            if (hasMore) {
                place.foldable(isOpen) { isOpen = !isOpen }
            } else {
                place.semantics(mergeDescendants = true) { }
            },
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(look.icon), contentDescription = null, Modifier.size(24.dp), tint = look.ink)
            Column(Modifier.weight(1f)) {
                Text(row.vacancyQuote, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(stringResource(look.word), color = look.ink, style = MaterialTheme.typography.bodyMedium)
                if (row.unverified) Hint(stringResource(R.string.skills_unverified))
            }
            if (hasMore) FoldArrow(isOpen)
        }
        if (isOpen && hasMore) {
            row.vacancyPhrase?.let { Words(R.string.stop_in_vacancy) { Quote(it) } }
            if (hasCvWords) {
                Words(R.string.skills_in_cv) {
                    val quote = row.cvQuote
                    when {
                        quote != null -> Quote(quote)
                        hasCvQuotes -> Text(stringResource(R.string.skills_quote_gone))
                        else -> Text(stringResource(R.string.analysis_waits))
                    }
                }
            }
        }
    }
}

@Composable
private fun Words(
    @StringRes label: Int,
    words: @Composable () -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Hint(stringResource(label))
    words()
}

private class Look(
    @DrawableRes val icon: Int,
    @StringRes val word: Int,
    val ink: Color,
)

/** A gap is not red: it is not a dealbreaker (FR-17). */
@Composable
private fun MatchAnswer.look(): Look {
    val palette = LocalPalette.current
    return when (this) {
        MatchAnswer.MISSING -> Look(R.drawable.ic_missing, R.string.skills_missing, palette.muted)
        MatchAnswer.PARTIAL -> Look(R.drawable.ic_partial, R.string.skills_partial, palette.ask)
        MatchAnswer.HAVE -> Look(R.drawable.ic_check, R.string.skills_have, palette.fit)
    }
}

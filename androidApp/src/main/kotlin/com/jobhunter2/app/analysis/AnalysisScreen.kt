package com.jobhunter2.app.analysis

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.R
import com.jobhunter2.app.ui.BackBar
import com.jobhunter2.app.ui.FailureMessage

/** The status and the verdict in words. Quotes, facts, questions and actions come with T27. */
@Composable
fun AnalysisScreen(viewModel: AnalysisViewModel, onBack: () -> Unit, onConnect: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onIntent(AnalysisIntent.Shown)
        onStopOrDispose { viewModel.onIntent(AnalysisIntent.Hidden) }
    }
    AnalysisContent(state, onBack, onConnect)
}

@Composable
private fun AnalysisContent(state: AnalysisState, onBack: () -> Unit, onConnect: () -> Unit) {
    Scaffold(topBar = { BackBar(stringResource(R.string.analysis_title), onBack) }) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val vacancy = state.vacancy
            when (vacancy?.status) {
                null -> if (state.failure == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                VacancyStatus.PROCESSING -> Processing(state.isLate)
                VacancyStatus.DONE -> Done(vacancy)
                VacancyStatus.NOT_A_VACANCY -> Status(stringResource(R.string.analysis_not_a_vacancy))
                VacancyStatus.UNSUPPORTED_LANGUAGE -> Status(stringResource(R.string.analysis_unsupported_language))
                VacancyStatus.PAGE_UNAVAILABLE -> Status(stringResource(R.string.analysis_page_unavailable))
                VacancyStatus.FAILED -> Status(stringResource(R.string.analysis_failed))
            }
            state.failure?.let { FailureMessage(it, onConnect) }
        }
    }
}

@Composable
private fun Processing(isLate: Boolean) {
    LinearProgressIndicator(Modifier.fillMaxWidth())
    Status(stringResource(if (isLate) R.string.analysis_late else R.string.analysis_processing))
}

@Composable
private fun Done(vacancy: Vacancy) {
    Column {
        Text(vacancy.title ?: stringResource(R.string.analysis_no_title), style = MaterialTheme.typography.titleLarge)
        vacancy.company?.let {
            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        }
    }
    val stops = vacancy.stopFactors.orEmpty().size
    when (vacancy.verdict) {
        Verdict.STOP -> Status(pluralStringResource(R.plurals.verdict_stop, stops, stops))
        Verdict.CLARIFY -> Status(stringResource(R.string.verdict_clarify))
        Verdict.FIT -> {
            Status(stringResource(R.string.verdict_fit))
            Text(stringResource(R.string.verdict_fit_note), style = MaterialTheme.typography.bodyLarge)
        }
        null -> Status(stringResource(R.string.verdict_none))
    }
}

/** TalkBack reads it when it changes: the user waits for it. */
@Composable
private fun Status(text: String) =
    Text(
        text = text,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )

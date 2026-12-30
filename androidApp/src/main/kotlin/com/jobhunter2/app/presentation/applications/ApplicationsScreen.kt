package com.jobhunter2.app.presentation.applications

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.app.R
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.applications.today
import com.jobhunter2.app.presentation.applications.ApplicationsIntent
import com.jobhunter2.app.presentation.applications.ApplicationsState
import com.jobhunter2.app.presentation.applications.ApplicationsViewModel
import com.jobhunter2.app.presentation.applications.ListRow
import com.jobhunter2.app.presentation.applications.Section
import com.jobhunter2.app.presentation.applications.SectionKind
import com.jobhunter2.app.presentation.applications.sections
import com.jobhunter2.app.presentation.ui.EmptyState
import com.jobhunter2.app.presentation.ui.FailureMessage
import com.jobhunter2.app.presentation.ui.Hint
import com.jobhunter2.app.presentation.ui.LoadFailure
import com.jobhunter2.app.presentation.ui.PrimaryButton
import com.jobhunter2.app.presentation.ui.dateTimeText
import com.jobhunter2.app.presentation.ui.isFontLarge
import com.jobhunter2.app.presentation.ui.language
import kotlin.time.Instant

@Composable
fun ApplicationsScreen(
    viewModel: ApplicationsViewModel,
    onPaste: () -> Unit,
    onSignIn: () -> Unit,
    onOpen: (ListRow) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onIntent(ApplicationsIntent.Shown)
        onStopOrDispose { viewModel.onIntent(ApplicationsIntent.Hidden) }
    }
    ApplicationsContent(state, viewModel::onIntent, onPaste, onSignIn, onOpen)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApplicationsContent(
    state: ApplicationsState,
    onIntent: (ApplicationsIntent) -> Unit,
    onPaste: () -> Unit,
    onSignIn: () -> Unit,
    onOpen: (ListRow) -> Unit,
) {
    val sections = state.sections
    val failure = state.failure
    // Without the first answer nobody knows if there are applications (FR-27).
    val isFirstUse = sections?.isEmpty() == true && state.refreshedAt != null && failure?.needsSignIn != true
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.applications_title)) },
                actions = { if (sections != null && !isFirstUse) AddButton(onPaste) },
            )
        },
    ) { padding ->
        val inside = Modifier.padding(padding)
        when {
            sections == null -> Unit
            isFirstUse ->
                EmptyState(
                    icon = R.drawable.ic_list,
                    title = stringResource(R.string.applications_empty_title),
                    text = stringResource(R.string.applications_empty_text),
                    modifier = inside,
                ) { PrimaryButton(stringResource(R.string.applications_paste), onPaste, hasPlus = true) }
            sections.isNotEmpty() ->
                PullToRefreshBox(state.isRefreshing, { onIntent(ApplicationsIntent.Refresh) }, inside) {
                    ApplicationList(state, sections, onSignIn, onOpen)
                }
            failure != null && !state.isRefreshing ->
                LoadFailure(failure, { onIntent(ApplicationsIntent.Refresh) }, onSignIn, inside)
            else -> LinearProgressIndicator(inside.padding(16.dp).fillMaxWidth())
        }
    }
}

@Composable
private fun AddButton(onClick: () -> Unit) {
    val text = stringResource(R.string.applications_add)
    if (isFontLarge()) {
        IconButton(onClick) { Icon(painterResource(R.drawable.ic_plus), contentDescription = text) }
    } else {
        Button(
            onClick = onClick,
            modifier = Modifier.padding(end = 12.dp).heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.small,
        ) {
            Icon(painterResource(R.drawable.ic_plus), contentDescription = null, Modifier.padding(end = 8.dp))
            Text(text)
        }
    }
}

@Composable
private fun ApplicationList(
    state: ApplicationsState,
    sections: List<Section>,
    onSignIn: () -> Unit,
    onOpen: (ListRow) -> Unit,
) {
    var isFinishedOpen by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    // The list keeps its first row in place, so a new section or a failure above it would stay out of sight.
    DisposableEffect(sections, state.failure) {
        if (!list.canScrollBackward) list.requestScrollToItem(0)
        onDispose {}
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
    ) {
        state.failure?.let { failure ->
            item("failure") { OldList(failure, state.refreshedAt, onSignIn) }
        }
        for ((kind, rows) in sections) {
            val isOpen = kind != SectionKind.FINISHED || isFinishedOpen
            item(kind.name) {
                SectionHeader(
                    kind = kind,
                    count = rows.size,
                    isOpen = isOpen,
                    onToggle = { isFinishedOpen = !isFinishedOpen }.takeIf { kind == SectionKind.FINISHED },
                )
            }
            if (isOpen) {
                itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                    ApplicationRow(row, state.today, index == 0, index == rows.lastIndex) { onOpen(row) }
                }
            }
        }
    }
}

/** Why the list can be old. Without a network it is not an error: the app works on. */
@Composable
private fun OldList(failure: ApiFailure, refreshedAt: Instant?, onSignIn: () -> Unit) =
    Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val time =
            refreshedAt?.let {
                dateTimeText(it, LocalResources.current.language, DateFormat.is24HourFormat(LocalContext.current))
            }
        if (failure == ApiFailure.ServerSilent && time != null) {
            Hint(stringResource(R.string.applications_offline, time))
        } else {
            FailureMessage(failure, onSignIn)
            if (time != null) Hint(stringResource(R.string.applications_refreshed, time))
        }
    }

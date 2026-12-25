package com.jobhunter2.app.applications

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.app.R
import com.jobhunter2.app.sending.title
import com.jobhunter2.app.ui.EmptyState
import com.jobhunter2.app.ui.PrimaryButton

/** The vacancies that are not sent yet. The list of applications comes with T29. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApplicationsScreen(viewModel: ApplicationsViewModel, onPaste: () -> Unit, onOpen: (key: String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.applications_title)) }) }) { padding ->
        val unsent = state.unsent ?: return@Scaffold
        if (unsent.isEmpty()) {
            EmptyState(
                icon = R.drawable.ic_list,
                title = stringResource(R.string.applications_empty_title),
                text = stringResource(R.string.applications_empty_text),
                modifier = Modifier.padding(padding),
            ) {
                PrimaryButton(stringResource(R.string.applications_paste), onPaste, hasPlus = true)
            }
        } else {
            Unsent(unsent, onPaste, onOpen, Modifier.padding(padding))
        }
    }
}

@Composable
private fun Unsent(
    rows: List<UnsentRow>,
    onPaste: () -> Unit,
    onOpen: (key: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Text(
                text = stringResource(R.string.applications_unsent),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleSmall,
            )
        }
        items(rows, key = { it.key }) { UnsentItem(it, onOpen) }
        item {
            PrimaryButton(
                text = stringResource(R.string.applications_paste),
                onClick = onPaste,
                modifier = Modifier.padding(16.dp),
                hasPlus = true,
            )
        }
    }
}

@Composable
private fun UnsentItem(row: UnsentRow, onOpen: (key: String) -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { onOpen(row.key) }
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = stringResource(row.status.title),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

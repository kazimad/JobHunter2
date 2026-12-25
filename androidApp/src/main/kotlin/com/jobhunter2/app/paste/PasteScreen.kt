package com.jobhunter2.app.paste

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jobhunter2.analysis.VACANCY_TEXT_LENGTH
import com.jobhunter2.app.R
import kotlinx.coroutines.flow.drop

/** Android kills an app that saves about a megabyte. A longer text is not a vacancy, so it is not worth saving. */
private const val SAVED_TEXT_LENGTH = 100_000

/** The text survives a rotation and the death of the process. The undo history does not: it would double the size. */
internal val VacancyTextSaver =
    Saver<TextFieldState, String>(
        save = { field -> field.text.toString().takeIf { it.length <= SAVED_TEXT_LENGTH } },
        restore = { TextFieldState(it) },
    )

@Composable
fun PasteScreen(onBack: () -> Unit, viewModel: PasteViewModel = viewModel { PasteViewModel() }) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    PasteContent(state, viewModel::onIntent, onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PasteContent(state: PasteState, onIntent: (PasteIntent) -> Unit, onBack: () -> Unit) {
    val field = rememberSaveable(saver = VacancyTextSaver) { TextFieldState() }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.drop(1).collect { onIntent(PasteIntent.Edit) }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.paste_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                state = field,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.paste_label)) },
                supportingText = {
                    Text(stringResource(R.string.paste_hint, VACANCY_TEXT_LENGTH.first, VACANCY_TEXT_LENGTH.last))
                },
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5, maxHeightInLines = 10),
                shape = MaterialTheme.shapes.small,
                colors =
                    OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            )
            if (state.notConnected) {
                Text(
                    text = stringResource(R.string.paste_not_connected),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Button(
                onClick = { onIntent(PasteIntent.Submit) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = field.text.isNotBlank(),
                shape = MaterialTheme.shapes.small,
            ) {
                Text(stringResource(R.string.paste_submit))
            }
        }
    }
}

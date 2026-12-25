package com.jobhunter2.app.paste

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.analysis.VACANCY_TEXT_LENGTH
import com.jobhunter2.app.R
import com.jobhunter2.app.ui.BackBar
import com.jobhunter2.app.ui.DeleteButton
import com.jobhunter2.app.ui.ErrorText
import com.jobhunter2.app.ui.PrimaryButton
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
fun PasteScreen(viewModel: PasteViewModel, onBack: () -> Unit, onSaved: (key: String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.savedKey) { state.savedKey?.let(onSaved) }
    LaunchedEffect(state.isDeleted) { if (state.isDeleted) onBack() }
    Scaffold(topBar = { BackBar(stringResource(R.string.paste_title), onBack) }) { padding ->
        val draft = state.draft ?: return@Scaffold
        PasteForm(state, draft, viewModel::onIntent, Modifier.padding(padding).consumeWindowInsets(padding))
    }
}

@Composable
private fun PasteForm(
    state: PasteState,
    draft: String,
    onIntent: (PasteIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val field = rememberSaveable(saver = VacancyTextSaver) { TextFieldState(draft) }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.drop(1).collect { onIntent(PasteIntent.Edit) }
    }
    val focus = LocalFocusManager.current
    Column(
        modifier =
            modifier
                .imePadding()
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OutlinedTextField(
            state = field,
            modifier = Modifier.fillMaxWidth(),
            // The text that is saved must stay the text on the screen.
            readOnly = state.isSaving,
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
        state.problem?.let { ErrorText(stringResource(it.text)) }
        PrimaryButton(
            text = stringResource(R.string.paste_submit),
            onClick = {
                // Closes the keyboard: it would cover the answer.
                focus.clearFocus()
                onIntent(PasteIntent.Submit(field.text.toString()))
            },
            enabled = field.text.isNotBlank(),
            isBusy = state.isSaving,
        )
        // The corrected vacancy is still in the list of the unsent ones.
        if (draft.isNotEmpty()) DeleteButton(onDelete = { onIntent(PasteIntent.Delete) })
    }
}

private val PasteProblem.text: Int
    get() =
        when (this) {
            PasteProblem.TOO_SHORT -> R.string.failure_text_too_short
            PasteProblem.TOO_LONG -> R.string.failure_text_too_long
            PasteProblem.NOTHING_SHARED -> R.string.share_nothing
            PasteProblem.SHARED_TOO_LONG -> R.string.share_too_long
        }

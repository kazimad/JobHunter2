package com.jobhunter2.app.presentation.paste

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.analysis.VACANCY_TEXT_LENGTH
import com.jobhunter2.app.R
import com.jobhunter2.app.presentation.paste.PasteIntent
import com.jobhunter2.app.presentation.paste.PasteProblem
import com.jobhunter2.app.presentation.paste.PasteState
import com.jobhunter2.app.presentation.paste.PasteViewModel
import com.jobhunter2.app.presentation.ui.BackBar
import com.jobhunter2.app.presentation.ui.DeleteButton
import com.jobhunter2.app.presentation.ui.ErrorText
import com.jobhunter2.app.presentation.ui.LongTextField
import com.jobhunter2.app.presentation.ui.PrimaryButton
import com.jobhunter2.app.presentation.ui.VacancyTextSaver
import kotlinx.coroutines.flow.drop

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
        LongTextField(
            field = field,
            label = stringResource(R.string.paste_label),
            hint = stringResource(R.string.paste_hint, VACANCY_TEXT_LENGTH.first, VACANCY_TEXT_LENGTH.last),
            // The text that is saved must stay the text on the screen.
            readOnly = state.isSaving,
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
        if (draft.isNotEmpty()) DeleteButton(R.string.delete_unsent_text, onDelete = { onIntent(PasteIntent.Delete) })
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

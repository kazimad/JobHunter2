package com.jobhunter2.app.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.analysis.MAX_CV_LENGTH
import com.jobhunter2.api.ContactKind
import com.jobhunter2.app.R
import com.jobhunter2.app.ui.BackBar
import com.jobhunter2.app.ui.Card
import com.jobhunter2.app.ui.DeleteButton
import com.jobhunter2.app.ui.FailureMessage
import com.jobhunter2.app.ui.LoadFailure
import com.jobhunter2.app.ui.LongTextField
import com.jobhunter2.app.ui.PrimaryButton
import com.jobhunter2.app.ui.Revealed

@Composable
fun CvScreen(viewModel: CvViewModel, onBack: () -> Unit, onConnect: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onIntent(CvIntent.Load)
        onStopOrDispose { }
    }
    CvContent(state, viewModel.field, viewModel::onIntent, onBack, onConnect)
}

@Composable
internal fun CvContent(
    state: CvState,
    field: TextFieldState,
    onIntent: (CvIntent) -> Unit,
    onBack: () -> Unit,
    onConnect: () -> Unit,
) = Scaffold(topBar = { BackBar(stringResource(R.string.cv_title), onBack) }) { padding ->
    when {
        state.isLoaded ->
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
            ) { CvForm(state, field, onIntent, onConnect) }
        state.failure != null ->
            LoadFailure(state.failure, { onIntent(CvIntent.Load) }, onConnect, Modifier.padding(padding))
        else -> LinearProgressIndicator(Modifier.padding(padding).padding(16.dp).fillMaxWidth())
    }
}

@Composable
private fun CvForm(state: CvState, field: TextFieldState, onIntent: (CvIntent) -> Unit, onConnect: () -> Unit) {
    val focus = LocalFocusManager.current
    val isEdited by remember(state.saved) {
        derivedStateOf { !field.text.contentEquals(state.saved.orEmpty()) }
    }
    Text(
        text = stringResource(R.string.cv_text),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyLarge,
    )
    // After the first change it is not the text that the server keeps.
    val answer = state.answer.takeUnless { isEdited }
    if (answer != null) Revealed(answer) { Answer(answer) }
    LongTextField(
        field = field,
        label = stringResource(R.string.cv_label),
        hint = stringResource(R.string.cv_hint, MAX_CV_LENGTH),
        readOnly = state.isBusy,
        maxLines = 16,
    )
    Revealed(state.failure) {
        state.failure?.let { FailureMessage(it, onConnect) }
        PrimaryButton(
            text = stringResource(R.string.save),
            onClick = {
                // Closes the keyboard: it would cover the answer.
                focus.clearFocus()
                onIntent(CvIntent.Save)
            },
            enabled = isEdited,
            isBusy = state.isBusy,
        )
    }
    if (state.saved != null) {
        DeleteButton(
            warning = R.string.cv_delete_text,
            onDelete = { onIntent(CvIntent.Delete) },
            enabled = !state.isBusy,
            text = R.string.cv_delete,
            title = R.string.cv_delete_title,
        )
    }
}

/** The server cannot find every address, and it never looks for a name, so the user has to check (FR-15). */
@Composable
private fun Answer(answer: CvAnswer) =
    Card(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.tertiary,
            )
            Text(
                text =
                    when (answer) {
                        CvAnswer.Deleted -> stringResource(R.string.cv_deleted)
                        is CvAnswer.Saved if answer.removed.isEmpty() -> stringResource(R.string.cv_nothing_removed)
                        is CvAnswer.Saved -> {
                            val removed = answer.removed.map { stringResource(it.label) }
                            stringResource(R.string.cv_removed, removed.joinToString())
                        }
                    },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (answer is CvAnswer.Saved) {
            Text(
                text = stringResource(R.string.cv_check),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }

@get:StringRes
private val ContactKind.label: Int
    get() =
        when (this) {
            ContactKind.PHONE -> R.string.contact_phone
            ContactKind.EMAIL -> R.string.contact_email
            ContactKind.ADDRESS -> R.string.contact_address
            ContactKind.LINK -> R.string.contact_link
        }

package com.jobhunter2.app.presentation.sending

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.app.R
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.presentation.sending.SendingIntent
import com.jobhunter2.app.presentation.sending.SendingState
import com.jobhunter2.app.presentation.sending.SendingViewModel
import com.jobhunter2.app.presentation.ui.BackBar
import com.jobhunter2.app.presentation.ui.DeleteButton
import com.jobhunter2.app.presentation.ui.PrimaryButton
import com.jobhunter2.app.presentation.ui.StatusText

/** For the user this is the same screen as the analysis: it has the same title, and the analysis takes its place. */
@Composable
fun SendingScreen(
    viewModel: SendingViewModel,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onEdit: () -> Unit,
    onSent: (vacancyId: String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state) {
        val vacancyId = state.vacancyId
        when {
            vacancyId != null -> onSent(vacancyId)
            state.isDeleted -> onBack()
            state.status?.needsAnotherText == true -> onEdit()
        }
    }
    SendingContent(state, viewModel::onIntent, onBack, onSignIn)
}

@Composable
private fun SendingContent(
    state: SendingState,
    onIntent: (SendingIntent) -> Unit,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
) {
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
            if (state.isGone) {
                StatusText(stringResource(R.string.sending_gone))
                return@Column
            }
            val status = state.status
            if (status == null || status == OutgoingStatus.NEW || status == OutgoingStatus.SENT) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (status == null) return@Column
            StatusText(outgoingText(status, state.opensAt))
            status.note?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge) }
            if (status == OutgoingStatus.UNKNOWN && state.requestId.isNotEmpty()) {
                Text(
                    stringResource(R.string.sending_request, state.requestId),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            when (status) {
                OutgoingStatus.NOT_CONNECTED, OutgoingStatus.WRONG_TOKEN ->
                    PrimaryButton(stringResource(R.string.sign_in), onSignIn)
                OutgoingStatus.SERVER_SILENT,
                OutgoingStatus.LIMIT_REACHED,
                OutgoingStatus.APP_OUTDATED,
                OutgoingStatus.UNKNOWN,
                -> PrimaryButton(stringResource(R.string.sending_again), { onIntent(SendingIntent.Again) })
                else -> Unit
            }
            if (status != OutgoingStatus.NEW && status != OutgoingStatus.SENT) {
                DeleteButton(R.string.delete_unsent_text, onDelete = { onIntent(SendingIntent.Delete) })
            }
        }
    }
}

/** What the app will do now. */
private val OutgoingStatus.note: Int?
    get() =
        when (this) {
            OutgoingStatus.NO_NETWORK -> R.string.sending_no_network_note
            OutgoingStatus.SERVER_SILENT -> R.string.sending_server_silent_note
            OutgoingStatus.NOT_CONNECTED, OutgoingStatus.WRONG_TOKEN -> R.string.sending_sign_in_note
            OutgoingStatus.LIMIT_REACHED,
            OutgoingStatus.APP_OUTDATED,
            OutgoingStatus.UNKNOWN,
            -> R.string.sending_saved_note
            else -> null
        }

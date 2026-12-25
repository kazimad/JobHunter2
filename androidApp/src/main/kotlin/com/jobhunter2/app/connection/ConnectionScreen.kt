package com.jobhunter2.app.connection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.app.R
import com.jobhunter2.app.ui.BackBar
import com.jobhunter2.app.ui.ErrorText
import com.jobhunter2.app.ui.PrimaryButton
import kotlinx.coroutines.flow.drop

@Composable
fun ConnectionScreen(viewModel: ConnectionViewModel, onBack: () -> Unit, onCriteria: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val needsCriteria = (state.answer as? ConnectionAnswer.Connected)?.needsCriteria == true
    LaunchedEffect(needsCriteria) { if (needsCriteria) onCriteria() }
    ConnectionContent(state, viewModel::onIntent, onBack)
}

@Composable
private fun ConnectionContent(state: ConnectionState, onIntent: (ConnectionIntent) -> Unit, onBack: () -> Unit) {
    // Not saveable on purpose: the system would keep the token in its own memory, not encrypted by us.
    val field = remember { TextFieldState() }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.drop(1).collect { onIntent(ConnectionIntent.Edit) }
    }
    val focus = LocalFocusManager.current
    val connect = {
        if (field.text.isNotBlank()) {
            // Closes the keyboard: it would cover the answer.
            focus.clearFocus()
            onIntent(ConnectionIntent.Connect(field.text.toString()))
        }
    }
    Scaffold(topBar = { BackBar(stringResource(R.string.connection_title), onBack) }) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_key),
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.connection_heading),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.connection_text),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
            )
            val answer = state.answer
            if (answer is ConnectionAnswer.Connected) {
                Text(
                    text = stringResource(R.string.connection_connected, answer.tokenEnding),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.tertiary,
                    style = MaterialTheme.typography.titleMedium,
                )
                PrimaryButton(stringResource(R.string.connection_done), onBack)
            } else {
                OutlinedSecureTextField(
                    state = field,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.connection_token)) },
                    isError = answer == ConnectionAnswer.WrongToken,
                    // The keyboard covers the button on a small screen.
                    onKeyboardAction = { connect() },
                    shape = MaterialTheme.shapes.small,
                )
                when (answer) {
                    ConnectionAnswer.WrongToken -> ErrorText(stringResource(R.string.connection_wrong_token))
                    ConnectionAnswer.ServerSilent -> ErrorText(stringResource(R.string.connection_server_silent))
                    else -> Unit
                }
                PrimaryButton(
                    text = stringResource(R.string.connection_connect),
                    onClick = connect,
                    enabled = field.text.isNotBlank(),
                    isBusy = state.isChecking,
                )
            }
        }
    }
}

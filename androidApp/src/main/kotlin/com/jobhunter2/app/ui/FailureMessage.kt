package com.jobhunter2.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jobhunter2.app.R
import com.jobhunter2.app.api.ApiFailure

/** The words of spec 003, FR-8. TalkBack reads them when they appear. Without a good token there is a way to enter it. */
@Composable
fun FailureMessage(failure: ApiFailure, onConnect: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        ErrorText(failure.text())
        if (failure.needsToken) {
            TextButton(onClick = onConnect, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.connection_enter_token))
            }
        }
    }
}

/** Instead of a screen that has nothing to show. */
@Composable
fun LoadFailure(failure: ApiFailure, onRetry: () -> Unit, onConnect: () -> Unit, modifier: Modifier = Modifier) =
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FailureMessage(failure, onConnect)
        if (!failure.needsToken) {
            SecondaryButton(stringResource(R.string.try_again), icon = null, onClick = onRetry)
        }
    }

@Composable
fun ErrorText(text: String, modifier: Modifier = Modifier) =
    Text(
        text = text,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyLarge,
    )

@Composable
private fun ApiFailure.text(): String =
    when (this) {
        ApiFailure.NotConnected -> stringResource(R.string.failure_not_connected)
        ApiFailure.WrongToken -> stringResource(R.string.failure_wrong_token)
        ApiFailure.TextTooShort -> stringResource(R.string.failure_text_too_short)
        ApiFailure.TextTooLong -> stringResource(R.string.failure_text_too_long)
        ApiFailure.LimitReached -> stringResource(R.string.failure_limit_reached)
        ApiFailure.NotFound -> stringResource(R.string.failure_not_found)
        ApiFailure.ServerSilent -> stringResource(R.string.failure_server_silent)
        ApiFailure.AppOutdated -> stringResource(R.string.failure_app_outdated)
        is ApiFailure.Unknown -> stringResource(R.string.failure_unknown, requestId)
    }

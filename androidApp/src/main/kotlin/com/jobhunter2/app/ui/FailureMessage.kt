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

/** The words of spec 003, FR-8. TalkBack reads them when they appear. Without a session there is a way to sign in. */
@Composable
fun FailureMessage(failure: ApiFailure, onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        ErrorText(failure.text())
        if (failure.needsSignIn) {
            TextButton(onClick = onSignIn, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.sign_in))
            }
        }
    }
}

/** Instead of a screen that has nothing to show. */
@Composable
fun LoadFailure(failure: ApiFailure, onRetry: () -> Unit, onSignIn: () -> Unit, modifier: Modifier = Modifier) =
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FailureMessage(failure, onSignIn)
        if (!failure.needsSignIn) {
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
        ApiFailure.SignedOut -> stringResource(R.string.failure_signed_out)
        ApiFailure.SessionEnded -> stringResource(R.string.failure_session_ended)
        ApiFailure.NotInvited -> stringResource(R.string.sign_in_not_invited)
        ApiFailure.TooManyAttempts -> stringResource(R.string.sign_in_too_many_attempts)
        ApiFailure.TextTooShort -> stringResource(R.string.failure_text_too_short)
        ApiFailure.TextTooLong -> stringResource(R.string.failure_text_too_long)
        ApiFailure.LimitReached -> stringResource(R.string.failure_limit_reached)
        ApiFailure.NotFound -> stringResource(R.string.failure_not_found)
        ApiFailure.ServerSilent -> stringResource(R.string.failure_server_silent)
        ApiFailure.AppOutdated -> stringResource(R.string.failure_app_outdated)
        is ApiFailure.Unknown -> stringResource(R.string.failure_unknown, requestId)
    }

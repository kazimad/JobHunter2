package com.jobhunter2.app.presentation.account

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.app.R
import com.jobhunter2.app.domain.account.SignInAnswer
import com.jobhunter2.app.domain.account.SignInFailure
import com.jobhunter2.app.presentation.account.SignInIntent
import com.jobhunter2.app.presentation.account.SignInState
import com.jobhunter2.app.presentation.account.SignInViewModel
import com.jobhunter2.app.presentation.ui.BackBar
import com.jobhunter2.app.presentation.ui.ErrorText

@Composable
fun SignInScreen(viewModel: SignInViewModel, onBack: () -> Unit, onEntered: suspend (SignInAnswer.Entered) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.entered) { state.entered?.let { onEntered(it) } }
    SignInContent(state, viewModel::onIntent, onBack)
}

@Composable
internal fun SignInContent(state: SignInState, onIntent: (SignInIntent) -> Unit, onBack: () -> Unit) {
    Scaffold(topBar = { BackBar(stringResource(R.string.sign_in_title), onBack) }) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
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
                text = stringResource(R.string.sign_in_heading),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.sign_in_text),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
            )
            state.failure?.let { ErrorText(stringResource(it.text)) }
            // After a success the screen closes, so the button must not react any more.
            GoogleButton({ onIntent(SignInIntent.SignIn) }, isBusy = state.isBusy || state.entered != null)
        }
    }
    state.unsent?.let { unsent ->
        UnsentDialog(
            unsent = unsent,
            title = R.string.sign_in_other_title,
            text = R.string.sign_in_other_text,
            confirm = R.string.sign_in_other_confirm,
            onConfirm = { onIntent(SignInIntent.Enter) },
            onCancel = { onIntent(SignInIntent.Refuse) },
        )
    }
}

@get:StringRes
private val SignInFailure.text: Int
    get() =
        when (this) {
            SignInFailure.NO_GOOGLE_ACCOUNT -> R.string.sign_in_no_google_account
            SignInFailure.NOT_INVITED -> R.string.sign_in_not_invited
            SignInFailure.NO_ANSWER -> R.string.sign_in_no_answer
            SignInFailure.REJECTED -> R.string.sign_in_rejected
            SignInFailure.TOO_MANY_ATTEMPTS -> R.string.sign_in_too_many_attempts
        }

/** The colours and the logo are from the rules of Google for this button, not from our palette. */
@Composable
private fun GoogleButton(onClick: () -> Unit, isBusy: Boolean) {
    val isDark = isSystemInDarkTheme()
    val container = if (isDark) Color(0xFF131314) else Color.White
    val content = if (isDark) Color(0xFFE3E3E3) else Color(0xFF1F1F1F)
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = !isBusy,
        shape = MaterialTheme.shapes.small,
        colors =
            ButtonDefaults.outlinedButtonColors(
                containerColor = container,
                contentColor = content,
                disabledContainerColor = container,
                disabledContentColor = content,
            ),
        border = BorderStroke(1.dp, if (isDark) Color(0xFF8E918F) else Color(0xFF747775)),
    ) {
        if (isBusy) {
            CircularProgressIndicator(Modifier.size(20.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
        } else {
            Icon(painterResource(R.drawable.ic_google), null, Modifier.size(20.dp), tint = Color.Unspecified)
        }
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.sign_in_google))
    }
}

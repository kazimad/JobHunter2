package com.jobhunter2.app.presentation.profile

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.app.R
import com.jobhunter2.app.presentation.account.UnsentDialog
import com.jobhunter2.app.presentation.analysis.FactWords
import com.jobhunter2.app.presentation.navigation.EditCriteria
import com.jobhunter2.app.presentation.navigation.EditCv
import com.jobhunter2.app.presentation.navigation.Privacy
import com.jobhunter2.app.presentation.navigation.Screen
import com.jobhunter2.app.presentation.navigation.SignIn
import com.jobhunter2.app.presentation.profile.ProfileIntent
import com.jobhunter2.app.presentation.profile.ProfileState
import com.jobhunter2.app.presentation.profile.ProfileState.Deletion
import com.jobhunter2.app.presentation.profile.ProfileViewModel
import com.jobhunter2.app.presentation.ui.FailureMessage
import com.jobhunter2.app.presentation.ui.PrimaryButton
import com.jobhunter2.app.presentation.ui.Revealed
import com.jobhunter2.app.presentation.ui.SecondaryButton
import com.jobhunter2.app.presentation.ui.SuccessCard

@Composable
fun ProfileScreen(viewModel: ProfileViewModel, onOpen: (Screen) -> Unit, onSignedOut: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onIntent(ProfileIntent.Shown)
        onStopOrDispose { }
    }
    LaunchedEffect(state.isSignedOut) { if (state.isSignedOut) onSignedOut() }
    ProfileContent(state, viewModel::onIntent, onOpen)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileContent(state: ProfileState, onIntent: (ProfileIntent) -> Unit, onOpen: (Screen) -> Unit) =
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.profile_title)) }) }) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.deletion == Deletion.Done) {
                SuccessCard(stringResource(R.string.deletion_done), stringResource(R.string.deletion_done_text))
            }
            state.failure?.let { FailureMessage(it, onSignIn = { onOpen(SignIn) }) }
            Rows {
                val words = LocalResources.current.let { remember(it) { FactWords(it) } }
                ProfileRow(
                    icon = R.drawable.ic_criteria,
                    title = stringResource(R.string.criteria_title),
                    detail =
                        state.saved?.let { saved ->
                            saved.criteria?.let(words::criteria) ?: stringResource(R.string.criteria_none)
                        },
                    onClick = { onOpen(EditCriteria) },
                )
                HorizontalDivider()
                ProfileRow(
                    icon = R.drawable.ic_text,
                    title = stringResource(R.string.cv_title),
                    detail = state.saved?.let { cvDetail(it.hasCv) },
                    onClick = { onOpen(EditCv) },
                )
                if (state.isSignedIn == false) {
                    HorizontalDivider()
                    ProfileRow(
                        icon = R.drawable.ic_key,
                        title = stringResource(R.string.sign_in_title),
                        detail = stringResource(R.string.profile_signed_out),
                        onClick = { onOpen(SignIn) },
                    )
                }
            }
            Rows {
                ProfileRow(
                    icon = R.drawable.ic_privacy,
                    title = stringResource(R.string.privacy_title),
                    detail = stringResource(R.string.privacy_detail),
                    onClick = { onOpen(Privacy) },
                )
                // Without a session the server has nothing to delete, and a vacancy that waits can be deleted in the list.
                if (state.isSignedIn != false) {
                    HorizontalDivider()
                    DeletionRow(onClick = { onIntent(ProfileIntent.AskToDelete) })
                }
            }
            if (state.isSignedIn == true) {
                SecondaryButton(stringResource(R.string.sign_out), icon = null, { onIntent(ProfileIntent.SignOut) })
            }
        }
        if (state.deletion is Deletion.Asking || state.deletion == Deletion.Running) {
            DeletionDialog(state, onIntent, onSignIn = { onOpen(SignIn) })
        }
        state.unsent?.let { unsent ->
            UnsentDialog(
                unsent = unsent,
                title = R.string.sign_out_title,
                text = R.string.sign_out_text,
                confirm = R.string.sign_out_confirm,
                onConfirm = { onIntent(ProfileIntent.LoseUnsent) },
                onCancel = { onIntent(ProfileIntent.KeepUnsent) },
            )
        }
    }

/** Spec 004, FR-22 and FR-23. While the server works, the question stays: another tap must not get in the way. */
@Composable
private fun DeletionDialog(state: ProfileState, onIntent: (ProfileIntent) -> Unit, onSignIn: () -> Unit) {
    val failure = (state.deletion as? Deletion.Asking)?.failure
    val isRunning = state.deletion == Deletion.Running
    val keep = { onIntent(ProfileIntent.KeepEverything) }
    AlertDialog(
        onDismissRequest = keep,
        title = { Text(stringResource(R.string.deletion_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                val vacancies =
                    if (state.vacancies == 0) {
                        stringResource(R.string.deletion_all_vacancies)
                    } else {
                        pluralStringResource(R.plurals.deletion_vacancies, state.vacancies, state.vacancies)
                    }
                Text(stringResource(R.string.deletion_text, vacancies))
                if (failure != null) {
                    Revealed(failure) {
                        FailureMessage(
                            failure,
                            onSignIn = {
                                keep()
                                onSignIn()
                            },
                        )
                        Text(stringResource(R.string.deletion_failed))
                    }
                }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (failure?.needsSignIn != true) {
                    PrimaryButton(
                        text = stringResource(if (failure == null) R.string.deletion_confirm else R.string.try_again),
                        onClick = { onIntent(ProfileIntent.DeleteEverything) },
                        isBusy = isRunning,
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                    )
                }
                SecondaryButton(
                    stringResource(R.string.deletion_keep),
                    icon = null,
                    onClick = keep,
                    enabled = !isRunning,
                )
            }
        },
    )
}

@Composable
private fun Rows(content: @Composable ColumnScope.() -> Unit) =
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(content = content)
    }

@Composable
private fun cvDetail(hasCv: Boolean) = stringResource(if (hasCv) R.string.cv_saved else R.string.cv_none)

/** An unknown [detail] keeps its place, so the rows do not jump when it comes. */
@Composable
private fun ProfileRow(
    @DrawableRes icon: Int,
    title: String,
    detail: String?,
    onClick: () -> Unit,
) = ListItem(
    headlineContent = { Text(title) },
    modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    supportingContent = { Text(detail.orEmpty()) },
    leadingContent = { Icon(painterResource(icon), contentDescription = null) },
    trailingContent = { Icon(painterResource(R.drawable.ic_right), contentDescription = null) },
    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
)

@Composable
private fun DeletionRow(onClick: () -> Unit) =
    ListItem(
        headlineContent = { Text(stringResource(R.string.deletion_row)) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        leadingContent = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
        colors =
            ListItemDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                headlineColor = MaterialTheme.colorScheme.error,
                leadingIconColor = MaterialTheme.colorScheme.error,
            ),
    )

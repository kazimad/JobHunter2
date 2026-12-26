package com.jobhunter2.app.profile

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
import com.jobhunter2.app.analysis.FactWords
import com.jobhunter2.app.navigation.Connection
import com.jobhunter2.app.navigation.EditCriteria
import com.jobhunter2.app.navigation.EditCv
import com.jobhunter2.app.navigation.Privacy
import com.jobhunter2.app.navigation.Screen
import com.jobhunter2.app.profile.ProfileState.Deletion
import com.jobhunter2.app.ui.FailureMessage
import com.jobhunter2.app.ui.PrimaryButton
import com.jobhunter2.app.ui.Revealed
import com.jobhunter2.app.ui.SecondaryButton
import com.jobhunter2.app.ui.SuccessCard

@Composable
fun ProfileScreen(viewModel: ProfileViewModel, onOpen: (Screen) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onIntent(ProfileIntent.Shown)
        onStopOrDispose { }
    }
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
            state.failure?.let { FailureMessage(it, onConnect = { onOpen(Connection) }) }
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
                HorizontalDivider()
                ProfileRow(
                    icon = R.drawable.ic_key,
                    title = stringResource(R.string.connection_title),
                    detail =
                        when (val connection = state.connection) {
                            ProfileState.Connection.Unknown -> null
                            ProfileState.Connection.None -> stringResource(R.string.profile_not_connected)
                            is ProfileState.Connection.Token ->
                                stringResource(R.string.connection_connected, connection.ending)
                        },
                    onClick = { onOpen(Connection) },
                )
            }
            Rows {
                ProfileRow(
                    icon = R.drawable.ic_privacy,
                    title = stringResource(R.string.privacy_title),
                    detail = stringResource(R.string.privacy_detail),
                    onClick = { onOpen(Privacy) },
                )
                // Without a token the server has nothing to delete, and a vacancy that waits can be deleted in the list.
                if (state.connection != ProfileState.Connection.None) {
                    HorizontalDivider()
                    DeletionRow(onClick = { onIntent(ProfileIntent.AskToDelete) })
                }
            }
        }
        if (state.deletion is Deletion.Asking || state.deletion == Deletion.Running) {
            DeletionDialog(state, onIntent, onConnect = { onOpen(Connection) })
        }
    }

/** Spec 004, FR-22 and FR-23. While the server works, the question stays: another tap must not get in the way. */
@Composable
private fun DeletionDialog(state: ProfileState, onIntent: (ProfileIntent) -> Unit, onConnect: () -> Unit) {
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
                        stringResource(R.string.deletion_vacancies)
                    } else {
                        pluralStringResource(R.plurals.deletion_vacancies, state.vacancies, state.vacancies)
                    }
                Text(stringResource(R.string.deletion_text, vacancies))
                if (failure != null) {
                    Revealed(failure) {
                        FailureMessage(
                            failure,
                            onConnect = {
                                keep()
                                onConnect()
                            },
                        )
                        Text(stringResource(R.string.deletion_failed))
                    }
                }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (failure?.needsToken != true) {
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

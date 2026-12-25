package com.jobhunter2.app.profile

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobhunter2.app.R
import com.jobhunter2.app.analysis.FactWords
import com.jobhunter2.app.ui.FailureMessage

@Composable
fun ProfileScreen(viewModel: ProfileViewModel, onCriteria: () -> Unit, onCv: () -> Unit, onConnection: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onIntent(ProfileIntent.Shown)
        onStopOrDispose { }
    }
    ProfileContent(state, onCriteria, onCv, onConnection)
}

/** Deleting everything comes with T39. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileContent(state: ProfileState, onCriteria: () -> Unit, onCv: () -> Unit, onConnection: () -> Unit) =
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
            state.failure?.let { FailureMessage(it, onConnection) }
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column {
                    val words = LocalResources.current.let { remember(it) { FactWords(it) } }
                    ProfileRow(
                        icon = R.drawable.ic_criteria,
                        title = stringResource(R.string.criteria_title),
                        detail =
                            state.saved?.let { saved ->
                                saved.criteria?.let(words::criteria) ?: stringResource(R.string.criteria_none)
                            },
                        onClick = onCriteria,
                    )
                    HorizontalDivider()
                    ProfileRow(
                        icon = R.drawable.ic_text,
                        title = stringResource(R.string.cv_title),
                        detail = state.saved?.let { cvDetail(it.hasCv) },
                        onClick = onCv,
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
                        onClick = onConnection,
                    )
                }
            }
        }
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

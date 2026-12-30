package com.jobhunter2.app.presentation.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobhunter2.app.R
import com.jobhunter2.app.presentation.ui.BackBar
import com.jobhunter2.app.presentation.ui.Hint
import com.jobhunter2.app.presentation.ui.SectionTitle

/**
 * The privacy policy (spec 004, FR-26 and FR-27). The texts are its only source. They change together with the code: a new kind of
 * data, a new receiver, or another time that something is kept.
 */
private enum class Section(
    @StringRes val title: Int,
    @StringRes val text: Int,
) {
    SERVER(R.string.privacy_server, R.string.privacy_server_text),
    PHONE(R.string.privacy_phone, R.string.privacy_phone_text),
    GOOGLE(R.string.privacy_google, R.string.privacy_google_text),
    CLAUDE(R.string.privacy_claude, R.string.privacy_claude_text),
    SITES(R.string.privacy_sites, R.string.privacy_sites_text),
    LOGS(R.string.privacy_logs, R.string.privacy_logs_text),
    CRASHES(R.string.privacy_crashes, R.string.privacy_crashes_text),
    DELETION(R.string.privacy_deletion, R.string.privacy_deletion_text),
}

@Composable
fun PrivacyScreen(onBack: () -> Unit) =
    Scaffold(topBar = { BackBar(stringResource(R.string.privacy_title), onBack) }) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.privacy_text), style = MaterialTheme.typography.bodyLarge)
                Hint(stringResource(R.string.privacy_date))
            }
            Section.entries.forEach { section ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(section.title))
                    Text(stringResource(section.text), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }

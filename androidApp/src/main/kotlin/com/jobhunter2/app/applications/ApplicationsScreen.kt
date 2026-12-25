package com.jobhunter2.app.applications

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobhunter2.app.R
import com.jobhunter2.app.ui.EmptyState

/** The list comes with T29. Until then there is nothing to show. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApplicationsScreen(onPaste: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.applications_title)) }) }) { padding ->
        EmptyState(
            icon = R.drawable.ic_list,
            title = stringResource(R.string.applications_empty_title),
            text = stringResource(R.string.applications_empty_text),
            modifier = Modifier.padding(padding),
        ) {
            Button(
                onClick = onPaste,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(painterResource(R.drawable.ic_plus), contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.applications_paste))
            }
        }
    }
}

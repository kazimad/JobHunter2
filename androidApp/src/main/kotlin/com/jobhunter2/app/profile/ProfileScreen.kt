package com.jobhunter2.app.profile

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.jobhunter2.app.R
import com.jobhunter2.app.ui.EmptyState

/** The connection comes with T25, the criteria and the CV with T28. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen() {
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.profile_title)) }) }) { padding ->
        EmptyState(
            icon = R.drawable.ic_person,
            title = stringResource(R.string.profile_empty_title),
            text = stringResource(R.string.profile_empty_text),
            modifier = Modifier.padding(padding),
        )
    }
}

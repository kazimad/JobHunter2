package com.jobhunter2.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobhunter2.app.R

/** Asks before it deletes a vacancy that is only on the phone: nothing can bring its text back. */
@Composable
fun DeleteButton(onDelete: () -> Unit) {
    var isAsking by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { isAsking = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
    }
    if (isAsking) {
        AlertDialog(
            onDismissRequest = { isAsking = false },
            title = { Text(stringResource(R.string.delete_unsent_title)) },
            text = { Text(stringResource(R.string.delete_unsent_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        isAsking = false
                        onDelete()
                    },
                ) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { isAsking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

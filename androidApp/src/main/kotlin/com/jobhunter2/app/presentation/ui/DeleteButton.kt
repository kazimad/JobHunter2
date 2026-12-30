package com.jobhunter2.app.presentation.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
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

/** Asks before it deletes. [warning] says what will be lost. */
@Composable
fun DeleteButton(
    @StringRes warning: Int,
    onDelete: () -> Unit,
    enabled: Boolean = true,
    @StringRes text: Int = R.string.delete,
    @StringRes title: Int = R.string.delete_title,
) {
    var isAsking by rememberSaveable { mutableStateOf(false) }
    TextButton(
        onClick = { isAsking = true },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) { Text(stringResource(text)) }
    if (isAsking) {
        DeleteDialog(
            warning = warning,
            onDelete = {
                isAsking = false
                onDelete()
            },
            onCancel = { isAsking = false },
            title = title,
        )
    }
}

@Composable
fun DeleteDialog(
    @StringRes warning: Int,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    @StringRes title: Int = R.string.delete_title,
) = AlertDialog(
    onDismissRequest = onCancel,
    title = { Text(stringResource(title)) },
    text = { Text(stringResource(warning)) },
    confirmButton = {
        TextButton(
            onClick = onDelete,
        ) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
    },
    dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
)

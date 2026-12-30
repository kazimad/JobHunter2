package com.jobhunter2.app.presentation.account

import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.jobhunter2.app.R
import com.jobhunter2.app.domain.account.Unsent

/** Asks before the phone loses what the server does not have (spec 005, FR-15 and FR-17). [text] has a place for the numbers. */
@Composable
fun UnsentDialog(
    unsent: Unsent,
    @StringRes title: Int,
    @StringRes text: Int,
    @StringRes confirm: Int,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val lost =
        listOfNotNull(
            unsent.vacancies.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.unsent_vacancies, it, it) },
            unsent.changes.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.unsent_changes, it, it) },
        ).joinToString()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(text, lost)) },
        confirmButton = {
            TextButton(onConfirm) { Text(stringResource(confirm), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

package com.jobhunter2.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier

/** Android kills an app that saves about a megabyte. A longer text is not a vacancy, so it is not worth saving. */
private const val SAVED_TEXT_LENGTH = 100_000

/** The text survives a rotation and the death of the process. The undo history does not: it would double the size. */
internal val VacancyTextSaver =
    Saver<TextFieldState, String>(
        save = { field -> field.text.toString().takeIf { it.length <= SAVED_TEXT_LENGTH } },
        restore = { TextFieldState(it) },
    )

@Composable
fun VacancyTextField(field: TextFieldState, label: String, hint: String, readOnly: Boolean) =
    OutlinedTextField(
        state = field,
        modifier = Modifier.fillMaxWidth(),
        readOnly = readOnly,
        label = { Text(label) },
        supportingText = { Text(hint) },
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5, maxHeightInLines = 10),
        shape = MaterialTheme.shapes.small,
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
    )

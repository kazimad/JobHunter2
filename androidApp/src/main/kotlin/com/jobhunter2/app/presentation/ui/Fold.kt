package com.jobhunter2.app.presentation.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.jobhunter2.app.R

/** A tap shows or hides more. TalkBack says which of the two it is now. */
@Composable
fun Modifier.foldable(isOpen: Boolean, onToggle: () -> Unit): Modifier {
    val state = stringResource(if (isOpen) R.string.section_is_open else R.string.section_is_closed)
    val action = stringResource(if (isOpen) R.string.section_close else R.string.section_open)
    return clickable(onClickLabel = action, role = Role.Button, onClick = onToggle)
        .semantics { stateDescription = state }
}

@Composable
fun FoldArrow(isOpen: Boolean) =
    Icon(
        painter = painterResource(R.drawable.ic_right),
        contentDescription = null,
        modifier = Modifier.size(20.dp).rotate(if (isOpen) -90f else 90f),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )

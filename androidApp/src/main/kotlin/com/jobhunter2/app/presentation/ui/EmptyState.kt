package com.jobhunter2.app.presentation.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Scrolls: with a large font the text does not fit a small screen (spec 003, NFR-4). */
@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BigIcon(icon, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
        action()
    }
}

/** One thing that happened, in words. The colour only helps (spec 003, NFR-3). */
@Composable
fun Message(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    background: Color,
    tint: Color,
) = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    BigIcon(icon, background, tint)
    StatusText(title)
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun BigIcon(
    @DrawableRes icon: Int,
    background: Color,
    tint: Color,
) = Box(
    modifier = Modifier.size(72.dp).background(background, MaterialTheme.shapes.large),
    contentAlignment = Alignment.Center,
) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(36.dp), tint = tint)
}

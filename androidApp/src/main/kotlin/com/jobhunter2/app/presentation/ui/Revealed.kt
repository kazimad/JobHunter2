package com.jobhunter2.app.presentation.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Scrolls to [content] when [news] appears: the button of the action can be far from it. */
@Composable
fun Revealed(news: Any?, content: @Composable () -> Unit) {
    val place = remember { BringIntoViewRequester() }
    LaunchedEffect(news) { if (news != null) place.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(place), verticalArrangement = Arrangement.spacedBy(16.dp)) { content() }
}

package com.jobhunter2.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.jobhunter2.app.theme.JobHunterTheme
import com.jobhunter2.app.ui.withLanguage
import java.util.Locale

/** A screen in [language], whatever the phone has. */
@Composable
fun InLanguage(language: String, content: @Composable () -> Unit) {
    val base = LocalContext.current
    val context = remember(base, language) { base.withLanguage(Locale.forLanguageTag(language)) }
    CompositionLocalProvider(
        LocalContext provides context,
        LocalConfiguration provides context.resources.configuration,
        LocalResources provides context.resources,
    ) { JobHunterTheme { content() } }
}

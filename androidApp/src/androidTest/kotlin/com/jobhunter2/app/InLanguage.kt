package com.jobhunter2.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.jobhunter2.app.presentation.theme.JobHunterTheme
import com.jobhunter2.app.presentation.ui.withLanguage
import kotlinx.coroutines.awaitCancellation
import java.util.Locale

/**
 * A screen in [language], whatever the phone has. The keyboard stays away: the tests do not wait for it, so on a slow phone it covered a
 * button between the scroll and the tap.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun InLanguage(language: String, content: @Composable () -> Unit) {
    val base = LocalContext.current
    val context = remember(base, language) { base.withLanguage(Locale.forLanguageTag(language)) }
    CompositionLocalProvider(
        LocalContext provides context,
        LocalConfiguration provides context.resources.configuration,
        LocalResources provides context.resources,
    ) {
        InterceptPlatformTextInput({ _, _ -> awaitCancellation() }) {
            JobHunterTheme { content() }
        }
    }
}

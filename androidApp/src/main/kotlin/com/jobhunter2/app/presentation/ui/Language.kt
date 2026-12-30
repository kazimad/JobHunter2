package com.jobhunter2.app.presentation.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.icu.text.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.jobhunter2.app.R
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant

/** The language of the words on the screen. With a German system it is English, and dates must be English too. */
val Resources.language: Locale get() = Locale.forLanguageTag(getString(R.string.language))

fun Context.withLanguage(language: Locale): Context =
    createConfigurationContext(Configuration(resources.configuration).apply { setLocale(language) })

/**
 * The calendar takes its words and dates from the system. With a German system it would be German inside an English app.
 * With the same language the system stays: it also knows the first day of the week.
 */
@Composable
fun InAppLanguage(content: @Composable () -> Unit) {
    val language = LocalResources.current.language
    if (LocalConfiguration.current.locales[0].language == language.language) return content()
    val base = LocalContext.current
    val context = remember(base, language) { base.withLanguage(language) }
    CompositionLocalProvider(
        LocalContext provides context,
        LocalConfiguration provides context.resources.configuration,
        LocalResources provides context.resources,
        content = content,
    )
}

/** The year is there only when it is not the current one. */
fun dateText(time: Instant, language: Locale, now: Instant = Clock.System.now()): String =
    time.format("dMMMM", language, now)

fun dateText(date: LocalDate, language: Locale, now: Instant = Clock.System.now()): String =
    dateText(
        date
            .toJavaLocalDate()
            .atTime(LocalTime.NOON)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toKotlinInstant(),
        language,
        now,
    )

fun dateTimeText(time: Instant, language: Locale, is24Hour: Boolean, now: Instant = Clock.System.now()): String =
    time.format(if (is24Hour) "dMMMMHm" else "dMMMMhm", language, now)

private fun Instant.format(parts: String, language: Locale, now: Instant): String {
    val withYear = if (year != now.year) "y$parts" else parts
    return DateFormat.getInstanceForSkeleton(withYear, language).format(Date(toEpochMilliseconds()))
}

private val Instant.year get() = toJavaInstant().atZone(ZoneId.systemDefault()).year

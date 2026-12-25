package com.jobhunter2.app.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.icu.text.DateFormat
import com.jobhunter2.app.R
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.toJavaInstant

/** The language of the words on the screen. With a German system it is English, and dates must be English too. */
val Resources.language: Locale get() = Locale.forLanguageTag(getString(R.string.language))

fun Context.withLanguage(language: Locale): Context =
    createConfigurationContext(Configuration(resources.configuration).apply { setLocale(language) })

/** The year is there only when it is not the current one. */
fun dateText(time: Instant, language: Locale, now: Instant = Clock.System.now()): String =
    time.format("dMMMM", language, now)

fun dateTimeText(time: Instant, language: Locale, is24Hour: Boolean, now: Instant = Clock.System.now()): String =
    time.format(if (is24Hour) "dMMMMHm" else "dMMMMhm", language, now)

private fun Instant.format(parts: String, language: Locale, now: Instant): String {
    val withYear = if (year != now.year) "y$parts" else parts
    return DateFormat.getInstanceForSkeleton(withYear, language).format(Date(toEpochMilliseconds()))
}

private val Instant.year get() = toJavaInstant().atZone(ZoneId.systemDefault()).year

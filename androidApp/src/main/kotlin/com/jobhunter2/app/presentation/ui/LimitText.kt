package com.jobhunter2.app.presentation.ui

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.jobhunter2.app.R
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * The money for today is spent. The server says when the next day begins, the phone shows it in its own time (spec 005, FR-26).
 * An answer of yesterday can still be on the phone, so [opensAt] can be over.
 */
@Composable
fun limitText(opensAt: Instant?, now: Instant = Clock.System.now()): String {
    if (opensAt == null) return stringResource(R.string.limit_reached)
    if (opensAt <= now) return stringResource(R.string.limit_is_over)
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val time = dateTimeText(opensAt, LocalResources.current.language, is24Hour, now)
    return stringResource(R.string.limit_reached_until, time)
}

package com.jobhunter2.app.data.crashes

import android.content.Context
import com.google.firebase.FirebaseApp
import java.lang.Thread.UncaughtExceptionHandler

/**
 * Sends crashes to Firebase Crashlytics (spec 004, FR-28 to FR-30, ADR-033).
 *
 * Only a release has `google-services.json`. Without it there is no [FirebaseApp], and nothing goes to Google.
 */
fun reportCrashes(context: Context) {
    FirebaseApp.initializeApp(context) ?: return
    // Crashlytics has just put its handler here. Ours stands before it and gives it an error without texts.
    val crashlytics = Thread.getDefaultUncaughtExceptionHandler() ?: return
    Thread.setDefaultUncaughtExceptionHandler(HandlerWithoutTexts(crashlytics))
}

internal class HandlerWithoutTexts(
    private val next: UncaughtExceptionHandler,
) : UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, error: Throwable) =
        next.uncaughtException(thread, error.withoutTexts())
}

/** Has the name of the real error instead of its message. */
internal class Crash(
    error: Throwable,
    cause: Crash?,
) : RuntimeException(error.javaClass.name, cause) {
    init {
        stackTrace = error.stackTrace
    }
}

/**
 * A message can hold a piece of a vacancy or of a CV: a JSON parser quotes the text that it could not read.
 * The server does the same with its log (spec 001, FR-16).
 */
internal fun Throwable.withoutTexts(): Crash =
    generateSequence(this) { it.cause }
        .take(MAX_CAUSES)
        .toList()
        .foldRight(null as Crash?) { error, cause -> Crash(error, cause) }!!

/** Errors can be causes of each other in a circle. */
private const val MAX_CAUSES = 8

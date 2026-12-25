package com.jobhunter2.app.share

import com.jobhunter2.app.navigation.Paste
import com.jobhunter2.app.navigation.Screen
import com.jobhunter2.app.navigation.Sending
import com.jobhunter2.app.outbox.OUTGOING_TEXT_LENGTH
import com.jobhunter2.app.paste.PasteProblem

/** The first screen after "Share" (spec 002, FR-1). What kind of text it is, the server decides. */
fun screenFor(sharedText: String?, key: String): Screen =
    when {
        sharedText.isNullOrBlank() -> Paste(problem = PasteProblem.NOTHING_SHARED)
        sharedText.length > OUTGOING_TEXT_LENGTH -> Paste(problem = PasteProblem.SHARED_TOO_LONG)
        else -> Sending(key)
    }

package com.jobhunter2.app.sending

import androidx.annotation.StringRes
import com.jobhunter2.app.R
import com.jobhunter2.app.outbox.OutgoingStatus

/** What happened, in the words of spec 003, FR-3 and FR-8. */
@get:StringRes
val OutgoingStatus.title: Int
    get() =
        when (this) {
            OutgoingStatus.NEW, OutgoingStatus.SENT -> R.string.sending_new
            OutgoingStatus.NO_NETWORK -> R.string.sending_no_network
            OutgoingStatus.SERVER_SILENT -> R.string.sending_server_silent
            OutgoingStatus.NOT_CONNECTED -> R.string.failure_not_connected
            OutgoingStatus.WRONG_TOKEN -> R.string.failure_wrong_token
            OutgoingStatus.LIMIT_REACHED -> R.string.failure_limit_reached
            OutgoingStatus.TEXT_TOO_SHORT -> R.string.failure_text_too_short
            OutgoingStatus.TEXT_TOO_LONG -> R.string.failure_text_too_long
            OutgoingStatus.APP_OUTDATED -> R.string.failure_app_outdated
            OutgoingStatus.UNKNOWN -> R.string.sending_unknown
        }

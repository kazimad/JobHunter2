package com.jobhunter2.app.presentation.sending

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.jobhunter2.app.R
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.presentation.ui.limitText
import kotlin.time.Instant

/** What happened, in the words of spec 003, FR-3 and FR-8. [opensAt] is only for a reached limit. */
@Composable
fun outgoingText(status: OutgoingStatus, opensAt: Instant?): String =
    when (status) {
        OutgoingStatus.NEW, OutgoingStatus.SENT -> stringResource(R.string.sending_new)
        OutgoingStatus.NO_NETWORK -> stringResource(R.string.sending_no_network)
        OutgoingStatus.SERVER_SILENT -> stringResource(R.string.sending_server_silent)
        OutgoingStatus.NOT_CONNECTED -> stringResource(R.string.failure_signed_out)
        OutgoingStatus.WRONG_TOKEN -> stringResource(R.string.failure_session_ended)
        OutgoingStatus.LIMIT_REACHED -> limitText(opensAt)
        OutgoingStatus.TEXT_TOO_SHORT -> stringResource(R.string.failure_text_too_short)
        OutgoingStatus.TEXT_TOO_LONG -> stringResource(R.string.failure_text_too_long)
        OutgoingStatus.APP_OUTDATED -> stringResource(R.string.failure_app_outdated)
        OutgoingStatus.UNKNOWN -> stringResource(R.string.sending_unknown)
    }

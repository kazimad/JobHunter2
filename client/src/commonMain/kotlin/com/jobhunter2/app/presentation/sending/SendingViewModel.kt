package com.jobhunter2.app.presentation.sending

import androidx.lifecycle.viewModelScope
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.presentation.mvi.MviViewModel
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

data class SendingState(
    /** Null until the phone finds the vacancy in its database. */
    val status: OutgoingStatus? = null,
    val requestId: String = "",
    /** The server has accepted the vacancy. The screen gives its place to the analysis. */
    val vacancyId: String? = null,
    /** It was deleted, here or on another screen. */
    val isGone: Boolean = false,
    val isDeleted: Boolean = false,
    /** Only for [OutgoingStatus.LIMIT_REACHED]. */
    val opensAt: Instant? = null,
)

sealed interface SendingIntent {
    data object Again : SendingIntent

    data object Delete : SendingIntent
}

/** Only shows the vacancy, the [outbox] sends it. */
@AssistedInject
class SendingViewModel internal constructor(
    @Assisted private val key: String,
    private val outbox: Outbox,
) : MviViewModel<SendingState, SendingIntent>(SendingState()) {
    val state: StateFlow<SendingState> = states

    init {
        viewModelScope.launch {
            outbox.watch(key).collectLatest { outgoing ->
                if (outgoing != null) {
                    setState {
                        SendingState(
                            outgoing.status,
                            outgoing.requestId.orEmpty(),
                            outgoing.vacancyId,
                            opensAt = outgoing.opensAt,
                        )
                    }
                } else {
                    // After "Share" the screen can be faster than the database.
                    delay(2.seconds)
                    setState { copy(isGone = true) }
                }
            }
        }
    }

    override fun onIntent(intent: SendingIntent) {
        viewModelScope.launch {
            when (intent) {
                SendingIntent.Again -> outbox.again(key)
                SendingIntent.Delete -> {
                    outbox.delete(key)
                    setState { copy(isDeleted = true) }
                }
            }
        }
    }

    @AssistedFactory
    internal fun interface Factory {
        fun create(key: String): SendingViewModel
    }
}

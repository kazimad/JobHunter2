package com.jobhunter2.app.paste

import com.jobhunter2.app.mvi.MviViewModel

data class PasteState(
    val notConnected: Boolean = false,
)

sealed interface PasteIntent {
    data object Edit : PasteIntent

    data object Submit : PasteIntent
}

/** There is no API client yet (T25), so the answer to every text is "not connected". */
class PasteViewModel : MviViewModel<PasteState, PasteIntent>(PasteState()) {
    override fun onIntent(intent: PasteIntent) =
        when (intent) {
            PasteIntent.Edit -> setState { copy(notConnected = false) }
            PasteIntent.Submit -> setState { copy(notConnected = true) }
        }
}

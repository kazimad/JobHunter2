package com.jobhunter2.app.paste

import androidx.lifecycle.viewModelScope
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.api.ApiResult
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.mvi.MviViewModel
import kotlinx.coroutines.launch
import java.util.UUID

data class PasteState(
    val isSending: Boolean = false,
    val failure: ApiFailure? = null,
    /** The server accepted the text under this id. The screen gives its place to the analysis. */
    val vacancyId: String? = null,
)

sealed interface PasteIntent {
    data object Edit : PasteIntent

    data class Submit(
        val text: String,
    ) : PasteIntent
}

class PasteViewModel(
    private val api: JobHunterApi,
) : MviViewModel<PasteState, PasteIntent>(PasteState()) {
    private var attempt: Attempt? = null

    override fun onIntent(intent: PasteIntent) {
        when (intent) {
            PasteIntent.Edit -> setState { copy(failure = null) }
            is PasteIntent.Submit -> if (!state.value.isSending) send(intent.text)
        }
    }

    private fun send(text: String) {
        // The answer could be lost after the server took the text. The same key does not start a second paid analysis.
        val current = attempt?.takeIf { it.text == text } ?: Attempt(text, UUID.randomUUID()).also { attempt = it }
        setState { PasteState(isSending = true) }
        viewModelScope.launch {
            val next =
                when (val result = api.createVacancy(current.text, current.key)) {
                    is ApiResult.Ok -> PasteState(vacancyId = result.value.id)
                    is ApiResult.Failed -> PasteState(failure = result.failure)
                }
            setState { next }
        }
    }

    private class Attempt(
        val text: String,
        val key: UUID,
    )
}

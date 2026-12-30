package com.jobhunter2.app.presentation.paste

import androidx.lifecycle.viewModelScope
import com.jobhunter2.app.domain.outbox.OUTGOING_TEXT_LENGTH
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.presentation.mvi.MviViewModel
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Why the user has to do something with the text. */
@Serializable
enum class PasteProblem {
    TOO_SHORT,
    TOO_LONG,

    /** Another app shared something without a text, for example a file. */
    NOTHING_SHARED,

    /** Another app shared a text that is much longer than a vacancy. It is not in the field. */
    SHARED_TOO_LONG,
}

data class PasteState(
    /** What the field shows at the start. Null while the phone reads it from the database. */
    val draft: String? = null,
    val problem: PasteProblem? = null,
    val isSaving: Boolean = false,
    /** The text is saved under this key and is on its way. */
    val savedKey: String? = null,
    val isDeleted: Boolean = false,
)

sealed interface PasteIntent {
    data object Edit : PasteIntent

    data class Submit(
        val text: String,
    ) : PasteIntent

    data object Delete : PasteIntent
}

/** [editedKey] is a saved vacancy whose text the server did not accept. The user corrects it here. */
@AssistedInject
class PasteViewModel internal constructor(
    @Assisted private val editedKey: String?,
    @Assisted problem: PasteProblem?,
    private val outbox: Outbox,
) : MviViewModel<PasteState, PasteIntent>(PasteState(draft = "".takeIf { editedKey == null }, problem = problem)) {
    val state: StateFlow<PasteState> = states

    init {
        if (editedKey != null) viewModelScope.launch { open(editedKey) }
    }

    override fun onIntent(intent: PasteIntent) {
        when (intent) {
            PasteIntent.Edit -> setState { copy(problem = null) }
            is PasteIntent.Submit -> if (!state.value.isSaving) submit(intent.text)
            PasteIntent.Delete -> editedKey?.let { delete(it) }
        }
    }

    private suspend fun open(key: String) {
        val outgoing = outbox.find(key)
        setState {
            copy(
                draft = outgoing?.text.orEmpty(),
                problem =
                    when (outgoing?.status) {
                        OutgoingStatus.TEXT_TOO_SHORT -> PasteProblem.TOO_SHORT
                        OutgoingStatus.TEXT_TOO_LONG -> PasteProblem.TOO_LONG
                        else -> null
                    },
            )
        }
    }

    private fun submit(text: String) {
        if (text.length > OUTGOING_TEXT_LENGTH) return setState { copy(problem = PasteProblem.TOO_LONG) }
        setState { copy(isSaving = true, problem = null) }
        viewModelScope.launch {
            val key = outbox.add(text, replacedKey = editedKey)
            setState { copy(savedKey = key) }
        }
    }

    private fun delete(key: String) {
        viewModelScope.launch {
            outbox.delete(key)
            setState { copy(isDeleted = true) }
        }
    }

    @AssistedFactory
    internal fun interface Factory {
        fun create(editedKey: String?, problem: PasteProblem?): PasteViewModel
    }
}

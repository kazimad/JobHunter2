package com.jobhunter2.app.presentation.profile

import androidx.lifecycle.viewModelScope
import com.jobhunter2.api.ContactKind
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult
import com.jobhunter2.app.domain.outbox.OUTGOING_TEXT_LENGTH
import com.jobhunter2.app.domain.profile.ProfileRepository
import com.jobhunter2.app.presentation.mvi.MviViewModel
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CvState(
    val isLoaded: Boolean = false,
    val isBusy: Boolean = false,
    /** What the server has, without contacts. Null when there is no CV. */
    val saved: String? = null,
    /** Grows with every text of the server. Then, and only then, the field has to show [saved] instead of what the user has typed. */
    val texts: Int = 0,
    /** What the server has done with the last request. True only while the field has the [saved] text. */
    val answer: CvAnswer? = null,
    val failure: ApiFailure? = null,
)

sealed interface CvAnswer {
    /** The server keeps the text without [removed] (spec 004, FR-13). */
    data class Saved(
        val removed: List<ContactKind>,
    ) : CvAnswer

    data object Deleted : CvAnswer
}

sealed interface CvIntent {
    /** The screen is visible, or the user tries again. */
    data object Load : CvIntent

    /** Not a data class: its text would show the CV. */
    class Save(
        val text: String,
    ) : CvIntent

    data object Delete : CvIntent
}

@Inject
class CvViewModel internal constructor(
    private val profiles: ProfileRepository,
) : MviViewModel<CvState, CvIntent>(CvState()) {
    val state: StateFlow<CvState> = states

    override fun onIntent(intent: CvIntent) {
        if (state.value.isBusy) return
        when (intent) {
            CvIntent.Load ->
                // The user can come back with a new session. Any other failure stays: the text is still not saved.
                if (state.value.isLoaded) {
                    setState { copy(failure = failure?.takeUnless { it.needsSignIn }) }
                } else {
                    load()
                }
            is CvIntent.Save -> save(intent.text)
            CvIntent.Delete -> save(null)
        }
    }

    private fun load() {
        setState { copy(isBusy = true, failure = null) }
        viewModelScope.launch {
            when (val result = profiles.profile()) {
                is ApiResult.Ok ->
                    setState { copy(isLoaded = true, isBusy = false, saved = result.value?.cv, texts = texts + 1) }
                is ApiResult.Failed -> setState { copy(isBusy = false, failure = result.failure) }
            }
        }
    }

    private fun save(text: String?) {
        setState { copy(isBusy = true, answer = null, failure = null) }
        viewModelScope.launch {
            val result =
                // The server would refuse it without reading, and the answer could be lost (spec 002, FR-1).
                if (text != null && text.length > OUTGOING_TEXT_LENGTH) {
                    ApiResult.Failed(ApiFailure.TextTooLong)
                } else {
                    // The user can leave the screen, and the server still gets the CV.
                    withContext(NonCancellable) { profiles.saveCv(text) }
                }
            when (result) {
                is ApiResult.Ok -> {
                    val cv = result.value.cv
                    val answer =
                        if (cv == null) CvAnswer.Deleted else CvAnswer.Saved(result.value.removedFromCv.orEmpty())
                    // The user has to see what the server keeps, not what they sent (FR-15).
                    setState { copy(isBusy = false, saved = cv, texts = texts + 1, answer = answer) }
                }
                is ApiResult.Failed -> setState { copy(isBusy = false, failure = result.failure) }
            }
        }
    }
}

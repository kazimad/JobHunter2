package com.jobhunter2.app.profile

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.viewModelScope
import com.jobhunter2.api.Change
import com.jobhunter2.api.ContactKind
import com.jobhunter2.api.ProfileUpdate
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.api.ApiResult
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.mvi.MviViewModel
import com.jobhunter2.app.outbox.OUTGOING_TEXT_LENGTH
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CvState(
    val isLoaded: Boolean = false,
    val isBusy: Boolean = false,
    /** What the server has, without contacts. Null when there is no CV. */
    val saved: String? = null,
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

    data object Save : CvIntent

    data object Delete : CvIntent
}

class CvViewModel(
    private val api: JobHunterApi,
    /** The server has another CV now, or none. Also when its answer is lost and nobody knows. */
    private val onSaved: suspend () -> Unit,
) : MviViewModel<CvState, CvIntent>(CvState()) {
    /**
     * Here and not in the saved state of the screen: the system would keep a CV with contacts in its own memory (FR-16).
     * So the text survives a rotation, but not the death of the process.
     */
    val field = TextFieldState()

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
            CvIntent.Save -> save(field.text.toString())
            CvIntent.Delete -> save(null)
        }
    }

    private fun load() {
        setState { copy(isBusy = true, failure = null) }
        viewModelScope.launch {
            when (val result = api.profile()) {
                is ApiResult.Ok -> {
                    val cv = result.value?.cv
                    field.setTextAndPlaceCursorAtEnd(cv.orEmpty())
                    setState { copy(isLoaded = true, isBusy = false, saved = cv) }
                }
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
                    withContext(NonCancellable) {
                        api.saveProfile(ProfileUpdate(cv = Change.To(text))).also {
                            if (it is ApiResult.Ok || it == ApiResult.Failed(ApiFailure.ServerSilent)) onSaved()
                        }
                    }
                }
            when (result) {
                is ApiResult.Ok -> {
                    val cv = result.value.cv
                    // The user has to see what the server keeps, not what they sent (FR-15).
                    field.setTextAndPlaceCursorAtEnd(cv.orEmpty())
                    val answer =
                        if (cv == null) CvAnswer.Deleted else CvAnswer.Saved(result.value.removedFromCv.orEmpty())
                    setState { copy(isBusy = false, saved = cv, answer = answer) }
                }
                is ApiResult.Failed -> setState { copy(isBusy = false, failure = result.failure) }
            }
        }
    }
}

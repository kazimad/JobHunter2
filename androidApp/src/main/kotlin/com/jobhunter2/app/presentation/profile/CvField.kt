package com.jobhunter2.app.presentation.profile

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jobhunter2.app.presentation.profile.CvState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * The text of the CV while the user edits it. Here and not in the saved state of the screen: the system would keep a CV with contacts
 * in its own memory (spec 004, FR-16). So the text survives a rotation, but not the death of the process.
 */
class CvField(
    states: Flow<CvState>,
) : ViewModel() {
    val text = TextFieldState()

    init {
        viewModelScope.launch {
            states.filter { it.texts > 0 }.distinctUntilChangedBy { it.texts }.collect {
                text.setTextAndPlaceCursorAtEnd(it.saved.orEmpty())
            }
        }
    }
}

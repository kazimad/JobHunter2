package com.jobhunter2.app.presentation.profile

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.presentation.profile.CvState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Spec 004, FR-11 and FR-15. The CV is invented. */
@OptIn(ExperimentalCoroutinesApi::class)
class CvFieldTest {
    @BeforeTest
    fun mainThread() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun noMainThread() = Dispatchers.resetMain()

    @Test
    fun `the field takes every text of the server and nothing else`() {
        val states = MutableStateFlow(CvState())
        val field = CvField(states).text
        assertEquals("", field.text.toString())

        states.value = CvState(isLoaded = true, saved = "Android developer", texts = 1)
        assertEquals("Android developer", field.text.toString())

        field.setTextAndPlaceCursorAtEnd("Android developer, +48 600 100 200")
        states.value = states.value.copy(isBusy = true)
        states.value = states.value.copy(isBusy = false, failure = ApiFailure.ServerSilent)
        assertEquals("Android developer, +48 600 100 200", field.text.toString())

        // The server keeps the same text as before: it has removed the phone number.
        states.value = CvState(isLoaded = true, saved = "Android developer", texts = 2)
        assertEquals("Android developer", field.text.toString())

        states.value = CvState(isLoaded = true, texts = 3)
        assertEquals("", field.text.toString())
    }
}

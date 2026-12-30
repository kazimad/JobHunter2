package com.jobhunter2.app.presentation.profile

import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.jobhunter2.api.ContactKind
import com.jobhunter2.app.InLanguage
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.presentation.profile.CvAnswer
import com.jobhunter2.app.presentation.profile.CvIntent
import com.jobhunter2.app.presentation.profile.CvState
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Spec 004, FR-12 to FR-17. The CV is invented. */
class CvScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(CvState(isLoaded = true))
    private val field = TextFieldState()
    private val intents = mutableListOf<CvIntent>()

    @Test
    fun aNewCvIsSaved() {
        show(CvState(isLoaded = true))
        // Spec 006, AC-37.
        rule.onNodeWithText("уходит в Claude, модель компании Anthropic", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Сохранить").assertIsNotEnabled()
        rule.onAllNodesWithText("Удалить CV").assertCountEquals(0)
        rule.onNode(hasSetTextAction()).performTextInput("Android developer")
        rule
            .onNodeWithText("Сохранить")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals("Android developer", (intents.single() as CvIntent.Save).text)
    }

    /** AC-31. */
    @Test
    fun theAnswerSaysWhatIsRemovedUntilTheTextChanges() {
        val kinds = listOf(ContactKind.PHONE, ContactKind.EMAIL, ContactKind.ADDRESS, ContactKind.LINK)
        saved(CvAnswer.Saved(kinds))
        rule
            .onNode(hasText("Убрано: телефон, почта, адрес, ссылки"))
            .assertIsDisplayed()
            .assertTextContains("Ниже текст, который хранит сервер. Проверьте, не остались ли в нём адрес и имя.")
        saved(CvAnswer.Saved(emptyList()))
        rule.onNodeWithText("CV сохранено, контактов не нашлось").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performScrollTo().performTextInput("!")
        rule.onAllNodesWithText("CV сохранено, контактов не нашлось").assertCountEquals(0)
        rule.onNodeWithText("Сохранить").performScrollTo().assertIsEnabled()
    }

    @Test
    fun deletingAsksFirst() {
        saved(answer = null)
        rule.onNodeWithText("Удалить CV").performScrollTo().performClick()
        rule.onNodeWithText("Удалить CV?").assertIsDisplayed()
        rule.onNodeWithText("Отмена").performClick()
        assertEquals(emptyList(), intents)
        rule.onNodeWithText("Удалить CV").performScrollTo().performClick()
        rule.onNodeWithText("Удалить").performClick()
        assertEquals(listOf<CvIntent>(CvIntent.Delete), intents)
        field.setTextAndPlaceCursorAtEnd("")
        show(CvState(isLoaded = true, answer = CvAnswer.Deleted))
        rule.onNodeWithText("CV удалено").assertIsDisplayed()
        rule.onAllNodesWithText("Удалить CV").assertCountEquals(0)
    }

    /** AC-20. */
    @Test
    fun withoutTheServerThereIsNoText() {
        show(CvState(failure = ApiFailure.ServerSilent))
        rule.onNodeWithText("Сервер не отвечает. Проверьте интернет.").assertIsDisplayed()
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        rule.onNodeWithText("Попробовать ещё раз").performClick()
        assertEquals(listOf<CvIntent>(CvIntent.Load), intents)
    }

    /** AC-17. The text stays, the old CV too. */
    @Test
    fun aFailureIsNextToTheButton() {
        saved(answer = null)
        rule.onNode(hasSetTextAction()).performTextInput("New ")
        // The button closes the keyboard.
        rule.onNodeWithText("Сохранить").performScrollTo().performClick()
        show(state.copy(failure = ApiFailure.TextTooLong))
        rule.onNodeWithText("Текст слишком длинный. Его можно сократить.").assertIsDisplayed()
        rule.onNodeWithText("Сохранить").assertIsEnabled()
    }

    private fun saved(answer: CvAnswer?) {
        field.setTextAndPlaceCursorAtEnd(CV)
        show(CvState(isLoaded = true, saved = CV, answer = answer))
    }

    private var isShown = false

    private fun show(newState: CvState) {
        state = newState
        if (!isShown) {
            isShown = true
            rule.setContent {
                InLanguage("ru") { CvContent(state, field, { intents += it }, onBack = {}, onSignIn = {}) }
            }
        }
        rule.waitForIdle()
    }

    private companion object {
        val CV = List(40) { "Line $it: Android developer, Kraków" }.joinToString("\n")
    }
}

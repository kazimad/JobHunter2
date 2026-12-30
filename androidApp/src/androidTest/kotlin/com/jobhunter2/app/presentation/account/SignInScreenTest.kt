package com.jobhunter2.app.presentation.account

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.jobhunter2.app.InLanguage
import com.jobhunter2.app.domain.account.SignInAnswer
import com.jobhunter2.app.domain.account.SignInFailure
import com.jobhunter2.app.domain.account.Unsent
import com.jobhunter2.app.presentation.account.SignInIntent
import com.jobhunter2.app.presentation.account.SignInState
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Spec 005, FR-7, FR-15 and FR-17. */
class SignInScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(SignInState())
    private val intents = mutableListOf<SignInIntent>()

    @Test
    fun ac11_everyReasonHasItsWordsAndTheButtonWorks() {
        show()
        val words =
            mapOf(
                SignInFailure.NO_GOOGLE_ACCOUNT to "Добавьте аккаунт Google в настройках телефона.",
                SignInFailure.NOT_INVITED to "Этого аккаунта нет в списке приглашённых. Можно выбрать другой.",
                SignInFailure.NO_ANSWER to "Войти не получилось. Проверьте сеть и попробуйте ещё раз.",
                SignInFailure.REJECTED to "Войти не получилось. Попробуйте ещё раз.",
                SignInFailure.TOO_MANY_ATTEMPTS to "Слишком много попыток. Попробуйте через минуту.",
            )
        assertEquals(SignInFailure.entries.toSet(), words.keys)
        for ((failure, text) in words) {
            state = SignInState(failure = failure)
            rule.onNodeWithText(text).performScrollTo().assertIsDisplayed()
            button().assertIsEnabled().performClick()
        }
        assertEquals(List<SignInIntent>(words.size) { SignInIntent.SignIn }, intents)
    }

    @Test
    fun theButtonWaitsForTheAnswer() {
        show()
        state = SignInState(isBusy = true)
        button().assertIsNotEnabled()
        // The screen closes a moment later.
        state = SignInState(entered = SignInAnswer.Entered(needsCriteria = false))
        button().assertIsNotEnabled()
    }

    @Test
    fun ac20_anotherPersonSeesWhatWillBeLost() {
        show()
        state = SignInState(unsent = Unsent(vacancies = 2, changes = 1))
        rule
            .onNodeWithText(
                "На телефоне есть неотправленное от прежнего аккаунта: 2 вакансии, 1 изменение. Если войти, это пропадёт.",
            ).assertIsDisplayed()
        rule.onNodeWithText("Отмена").performClick()
        rule.onNodeWithText("Войти и удалить").performClick()
        assertEquals(listOf<SignInIntent>(SignInIntent.Refuse, SignInIntent.Enter), intents)

        state = SignInState(unsent = Unsent(vacancies = 0, changes = 5))
        rule.onNodeWithText("прежнего аккаунта: 5 изменений.", substring = true).assertIsDisplayed()
        rule.onAllNodesWithText("вакансий", substring = true).assertCountEquals(0)
    }

    private fun button() = rule.onNodeWithText("Войти через Google").performScrollTo()

    private fun show() =
        rule.setContent {
            InLanguage("ru") { SignInContent(state, onIntent = { intents += it }, onBack = {}) }
        }
}

package com.jobhunter2.app.profile

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.app.InLanguage
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.navigation.Connection
import com.jobhunter2.app.navigation.EditCriteria
import com.jobhunter2.app.navigation.EditCv
import com.jobhunter2.app.navigation.Privacy
import com.jobhunter2.app.navigation.Screen
import com.jobhunter2.app.profile.ProfileState.Deletion
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Spec 004, AC-27, AC-38 and AC-43. */
class ProfileScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(ProfileState())
    private val opened = mutableListOf<Screen>()
    private val intents = mutableListOf<ProfileIntent>()

    @Test
    fun rowsSayWhatIsSavedAndOpenTheirScreens() {
        show()
        val token = ProfileState.Connection.Token("7f3a")
        state = ProfileState(token, ProfileState.Saved(criteria = null, hasCv = false))
        row("Критерии").assertTextContains("Не заполнены, поэтому вердиктов нет")
        row("CV").assertTextContains("Не добавлено")
        row("Подключение").assertTextContains("Подключено, токен заканчивается на 7f3a")

        val criteria =
            Criteria(setOf(WorkMode.REMOTE), setOf(ContractType.B2B), LanguageSkill.UP_TO_B1, LanguageSkill.C1_PLUS)
        state = ProfileState(token, ProfileState.Saved(criteria, hasCv = true))
        row("Критерии")
            .assertTextContains("Удалённо · B2B · Польский язык: До B1 · Английский язык: C1 и выше")
            .performClick()
        row("CV").assertTextContains("Сохранено, без контактов").performClick()
        row("Подключение").performClick()
        row("Приватность").performClick()
        assertEquals(listOf(EditCriteria, EditCv, Connection, Privacy), opened)

        state = ProfileState(token, failure = ApiFailure.ServerSilent)
        rule.onNodeWithText("Сервер не отвечает. Проверьте интернет.").assertIsDisplayed()
        state = ProfileState(ProfileState.Connection.None)
        row("Подключение").assertTextContains("Не подключено")
        rule.onNodeWithText("Удалить все данные").assertDoesNotExist()
    }

    @Test
    fun ac43_theQuestionSaysWhatWillBeLost() {
        show()
        state = ProfileState(ProfileState.Connection.Token("7f3a"), vacancies = 21)
        row("Удалить все данные").performClick()
        assertEquals(listOf<ProfileIntent>(ProfileIntent.AskToDelete), intents)
        state = state.copy(deletion = Deletion.Asking())
        rule.onNodeWithText("CV, 21 вакансия с разбором, отклики", substring = true).assertIsDisplayed()
        row("Оставить").performClick()
        row("Удалить всё").performClick()
        assertEquals(listOf(ProfileIntent.KeepEverything, ProfileIntent.DeleteEverything), intents.drop(1))

        state = state.copy(deletion = Deletion.Running)
        row("Удалить всё").assertIsNotEnabled()
        row("Оставить").assertIsNotEnabled()
    }

    @Test
    fun ac27_aFailureOffersAnotherTryOrTheToken() {
        show()
        state = ProfileState(ProfileState.Connection.Token("7f3a"), deletion = Deletion.Asking(ApiFailure.ServerSilent))
        rule.onNodeWithText("Сервер не отвечает. Проверьте интернет.").assertIsDisplayed()
        rule.onNodeWithText("На телефоне всё осталось на месте.").assertIsDisplayed()
        row("Попробовать ещё раз").performClick()
        state = state.copy(deletion = Deletion.Asking(ApiFailure.WrongToken))
        rule.onNodeWithText("Попробовать ещё раз").assertDoesNotExist()
        row("Ввести токен").performClick()
        assertEquals(listOf(ProfileIntent.DeleteEverything, ProfileIntent.KeepEverything), intents)
        assertEquals(listOf<Screen>(Connection), opened)

        state = ProfileState(ProfileState.Connection.None, deletion = Deletion.Done)
        rule.onNodeWithText("Все данные удалены").assertIsDisplayed()
        rule.onNodeWithText("Удалить все данные?").assertDoesNotExist()
    }

    private fun show() =
        rule.setContent { InLanguage("ru") { ProfileContent(state, { intents += it }, { opened += it }) } }

    private fun row(title: String) = rule.onNodeWithText(title).assertIsDisplayed()
}

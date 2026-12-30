package com.jobhunter2.app.presentation.profile

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.app.InLanguage
import com.jobhunter2.app.domain.account.Unsent
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.presentation.navigation.EditCriteria
import com.jobhunter2.app.presentation.navigation.EditCv
import com.jobhunter2.app.presentation.navigation.Privacy
import com.jobhunter2.app.presentation.navigation.Screen
import com.jobhunter2.app.presentation.navigation.SignIn
import com.jobhunter2.app.presentation.profile.ProfileIntent
import com.jobhunter2.app.presentation.profile.ProfileState
import com.jobhunter2.app.presentation.profile.ProfileState.Deletion
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Spec 004, AC-27, AC-38 and AC-43, and the sign-out of spec 005. */
class ProfileScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(ProfileState())
    private val opened = mutableListOf<Screen>()
    private val intents = mutableListOf<ProfileIntent>()

    @Test
    fun rowsSayWhatIsSavedAndOpenTheirScreens() {
        show()
        state = ProfileState(true, ProfileState.Saved(criteria = null, hasCv = false))
        row("Критерии").assertTextContains("Не заполнены, поэтому вердиктов нет")
        row("CV").assertTextContains("Не добавлено")
        rule.onAllNodesWithText("Вход").assertCountEquals(0)

        val criteria =
            Criteria(setOf(WorkMode.REMOTE), setOf(ContractType.B2B), LanguageSkill.UP_TO_B1, LanguageSkill.C1_PLUS)
        state = ProfileState(true, ProfileState.Saved(criteria, hasCv = true))
        row("Критерии")
            .assertTextContains("Удалённо · B2B · Польский язык: До B1 · Английский язык: C1 и выше")
            .performClick()
        row("CV").assertTextContains("Сохранено, без контактов").performClick()
        row("Приватность").performClick()
        state = ProfileState(true, failure = ApiFailure.ServerSilent)
        rule.onNodeWithText("Сервер не отвечает. Проверьте интернет.").assertIsDisplayed()
        state = ProfileState(isSignedIn = false)
        row("Вход").assertTextContains("Вы не вошли").performClick()
        rule.onAllNodesWithText("Выйти").assertCountEquals(0)
        rule.onAllNodesWithText("Удалить все данные").assertCountEquals(0)
        assertEquals(listOf(EditCriteria, EditCv, Privacy, SignIn), opened)
    }

    /** Spec 005, AC-17. */
    @Test
    fun aSignOutNamesWhatWillBeLost() {
        show()
        state = ProfileState(isSignedIn = true)
        rule.onNodeWithText("Выйти").performScrollTo().performClick()
        state = ProfileState(isSignedIn = true, unsent = Unsent(vacancies = 2, changes = 1))
        rule
            .onNodeWithText("Это есть только на телефоне: 2 вакансии, 1 изменение. Если выйти, это пропадёт.")
            .assertIsDisplayed()
        rule.onNodeWithText("Отмена").performClick()
        rule.onNodeWithText("Выйти и удалить").performClick()
        assertEquals(
            listOf<ProfileIntent>(ProfileIntent.SignOut, ProfileIntent.KeepUnsent, ProfileIntent.LoseUnsent),
            intents,
        )
    }

    @Test
    fun ac43_theQuestionSaysWhatWillBeLost() {
        show()
        state = ProfileState(isSignedIn = true, vacancies = 21)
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
    fun ac27_aFailureOffersAnotherTryOrTheSignIn() {
        show()
        state = ProfileState(isSignedIn = true, deletion = Deletion.Asking(ApiFailure.ServerSilent))
        rule.onNodeWithText("Сервер не отвечает. Проверьте интернет.").assertIsDisplayed()
        rule.onNodeWithText("На телефоне всё осталось на месте.").assertIsDisplayed()
        row("Попробовать ещё раз").performClick()
        state = state.copy(deletion = Deletion.Asking(ApiFailure.SessionEnded))
        rule.onNodeWithText("Попробовать ещё раз").assertDoesNotExist()
        row("Войти").performClick()
        assertEquals(listOf(ProfileIntent.DeleteEverything, ProfileIntent.KeepEverything), intents)
        assertEquals(listOf<Screen>(SignIn), opened)

        state = ProfileState(isSignedIn = false, deletion = Deletion.Done)
        rule.onNodeWithText("Все данные удалены").assertIsDisplayed()
        rule.onNodeWithText("Удалить все данные?").assertDoesNotExist()
    }

    private fun show() =
        rule.setContent { InLanguage("ru") { ProfileContent(state, { intents += it }, { opened += it }) } }

    private fun row(title: String) = rule.onNodeWithText(title).assertIsDisplayed()
}

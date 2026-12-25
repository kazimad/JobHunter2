package com.jobhunter2.app.profile

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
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
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Spec 004, AC-38. */
class ProfileScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(ProfileState())
    private val opened = mutableListOf<String>()

    @Test
    fun rowsSayWhatIsSavedAndOpenTheirScreens() {
        rule.setContent {
            InLanguage("ru") {
                ProfileContent(state, { opened += "criteria" }, { opened += "cv" }, { opened += "connection" })
            }
        }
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
        assertEquals(listOf("criteria", "cv", "connection"), opened)

        state = ProfileState(token, failure = ApiFailure.ServerSilent)
        rule.onNodeWithText("Сервер не отвечает. Проверьте интернет.").assertIsDisplayed()
        state = ProfileState(ProfileState.Connection.None)
        row("Подключение").assertTextContains("Не подключено")
    }

    private fun row(title: String) = rule.onNodeWithText(title).assertIsDisplayed()
}

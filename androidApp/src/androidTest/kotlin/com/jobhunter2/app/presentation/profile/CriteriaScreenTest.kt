package com.jobhunter2.app.presentation.profile

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.MinRate
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.app.InLanguage
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.presentation.profile.CriteriaIntent
import com.jobhunter2.app.presentation.profile.CriteriaState
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Spec 004, FR-1 to FR-6 and FR-11. */
class CriteriaScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val screen = StateRestorationTester(rule)
    private var state by mutableStateOf(CriteriaState(isLoaded = true))
    private val intents = mutableListOf<CriteriaIntent>()
    private var signIns = 0
    private var listed = 0

    /** AC-2. */
    @Test
    fun theFirstFormIsEmptyAndIsFilledByHand() {
        show(CriteriaState(isLoaded = true))
        rule.onNodeWithText("Ваши критерии").assertIsDisplayed()
        for (level in listOf("Не знаю", "До B1", "B2", "C1 и выше")) {
            rule.onAllNodesWithText(level).assertCountEquals(2)
            repeat(2) { rule.onAllNodesWithText(level)[it].assertIsNotSelected() }
        }
        rule.onNodeWithText("Выберите формат, контракт и уровни языков").assertIsDisplayed()
        rule.onNodeWithText("Сохранить").assertIsNotEnabled()

        tap("Удалённо")
        tap("Гибрид")
        tap("Офис")
        tap("Офис")
        tap("B2B")
        tap("Не знаю", 0)
        tap("До B1", 0)
        rule.onNodeWithText("Сохранить").assertIsNotEnabled()
        tap("C1 и выше", 1)
        rule.onAllNodesWithText("Не знаю")[0].assertIsNotSelected()
        rule.onAllNodesWithText("До B1")[0].assertIsSelected()
        // The form is saved without the optional part.
        rule.onNodeWithText("Сохранить").assertIsEnabled().performClick()
        val simple =
            Criteria(
                workModes = setOf(WorkMode.REMOTE, WorkMode.HYBRID),
                contracts = setOf(ContractType.B2B),
                polish = LanguageSkill.UP_TO_B1,
                english = LanguageSkill.C1_PLUS,
            )
        assertEquals(CriteriaIntent.Save(simple), intents.last())

        field("Часов в неделю, не больше").performTextReplacement("37,5")
        field("Ставка на B2B, от").performTextReplacement("24 000")
        choose("Валюта", "EUR")
        choose("Период", "в месяц")
        rule
            .onNodeWithText("Нужна вторая работа")
            .performScrollTo()
            .assertIsOff()
            .performClick()
            .assertIsOn()
        rule.onNodeWithText("Сохранить").performClick()
        val full =
            simple.copy(
                maxHoursPerWeek = 37.5,
                minRate = MinRate(24_000.0, Currency.EUR, Period.MONTH),
                needsParallelWork = true,
            )
        assertEquals(CriteriaIntent.Save(full), intents.last())
    }

    /** AC-37. */
    @Test
    fun aWrongNumberIsExplainedNextToTheField() {
        show(CriteriaState(isLoaded = true, saved = saved))
        field("Часов в неделю, не больше").performTextReplacement("81")
        rule.onNodeWithText("От 1 до 80 часов, например 37,5").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Сохранить").assertIsNotEnabled()
        field("Часов в неделю, не больше").performTextReplacement("")
        rule.onAllNodesWithText("От 1 до 80 часов, например 37,5").assertCountEquals(0)
        field("Ставка на B2B, от").performTextReplacement("24,000")
        rule.onNodeWithText("Число больше нуля, например 110 или 110,50").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Сохранить").assertIsNotEnabled()
        field("Ставка на B2B, от").performTextReplacement("")
        rule.onNodeWithText("Сохранить").performClick()
        assertEquals(CriteriaIntent.Save(saved.copy(maxHoursPerWeek = null, minRate = null)), intents.last())
    }

    /** AC-39: what is entered is there after the system closed the app. */
    @Test
    fun theFormSurvivesRecreation() {
        show(CriteriaState(isLoaded = true, saved = saved))
        tap("Офис")
        field("Часов в неделю, не больше").performTextReplacement("20,")
        choose("Валюта", "GBP")
        screen.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Офис").performScrollTo().assertIsSelected()
        field("Часов в неделю, не больше").assertExists()
        rule.onNodeWithText("20,").assertExists()
        rule.onNodeWithText("GBP").assertExists()
    }

    /** AC-13 and FR-6. */
    @Test
    fun answersAreNextToTheButton() {
        show(CriteriaState(isLoaded = true, saved = saved))
        tap("Офис")
        for ((count, words) in listOf(
            0 to "Критерии сохранены",
            1 to "Вердикт изменился у 1 вакансии",
            3 to "Вердикт изменился у 3 вакансий",
            21 to "Вердикт изменился у 21 вакансии",
        )) {
            show(CriteriaState(isLoaded = true, saved = saved, changedVerdicts = count))
            rule.onNodeWithText(words).assertIsDisplayed()
            rule.onAllNodesWithText("Список").assertCountEquals(if (count == 0) 0 else 1)
        }
        rule.onNodeWithText("Список").performClick()
        assertEquals(1, listed)
        show(CriteriaState(isLoaded = true, saved = saved, failure = ApiFailure.ServerSilent))
        rule.onNodeWithText("Сервер не отвечает. Проверьте интернет.").assertIsDisplayed()
        rule.onNodeWithText("Офис").performScrollTo().assertIsSelected()
        rule.onNodeWithText("Сохранить").assertIsEnabled()
        show(CriteriaState(isLoaded = true, saved = saved, failure = ApiFailure.SessionEnded))
        rule.onNodeWithText("Войти").performClick()
        assertEquals(1, signIns)
        show(CriteriaState(isLoaded = true, saved = saved, isBusy = true))
        rule.onNodeWithText("Сохранить").assertIsNotEnabled()
        rule.onNodeWithText("Гибрид").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun withoutTheServerThereIsNoForm() {
        show(CriteriaState(failure = ApiFailure.ServerSilent))
        rule.onAllNodesWithText("Сохранить").assertCountEquals(0)
        rule.onAllNodesWithText("Удалённо").assertCountEquals(0)
        rule.onNodeWithText("Попробовать ещё раз").performClick()
        assertEquals(CriteriaIntent.Load, intents.last())
    }

    /** TalkBack says if one or several can be chosen. */
    @Test
    fun choicesHaveTheirRoles() {
        show(CriteriaState(isLoaded = true, saved = saved))
        rule
            .onAllNodes(
                role(Role.Checkbox),
            ).assertCountEquals(WorkMode.entries.size - 1 + ContractType.entries.size - 1)
        rule.onAllNodes(role(Role.RadioButton)).assertCountEquals(2 * LanguageSkill.entries.size)
        rule.onAllNodes(role(Role.Switch)).assertCountEquals(1)
    }

    private val saved =
        Criteria(
            workModes = setOf(WorkMode.REMOTE),
            contracts = setOf(ContractType.B2B),
            polish = LanguageSkill.UP_TO_B1,
            english = LanguageSkill.B2,
            maxHoursPerWeek = 40.0,
            minRate = MinRate(110.0, Currency.PLN, Period.HOUR),
        )

    private fun role(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private fun tap(text: String, index: Int = 0) =
        rule.onAllNodesWithText(text)[index].performScrollTo().performClick()

    private fun field(label: String) = rule.onNode(hasText(label) and hasSetTextAction()).performScrollTo()

    private fun choose(label: String, option: String) {
        rule.onNodeWithText(label).performScrollTo().performClick()
        rule.onNodeWithText(option).performClick()
    }

    private var isShown = false

    private fun show(newState: CriteriaState) {
        state = newState
        if (!isShown) {
            isShown = true
            screen.setContent {
                InLanguage("ru") {
                    CriteriaContent(state, { intents += it }, {}, onSignIn = { signIns++ }, onList = { listed++ })
                }
            }
        }
        rule.waitForIdle()
    }
}

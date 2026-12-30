package com.jobhunter2.app.presentation.applications

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.PageProblem
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancySummary
import com.jobhunter2.app.InLanguage
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.applications.today
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.presentation.applications.ApplicationsIntent
import com.jobhunter2.app.presentation.applications.ApplicationsState
import com.jobhunter2.app.presentation.applications.ListRow
import com.jobhunter2.app.presentation.applications.Section
import com.jobhunter2.app.presentation.applications.SectionKind
import com.jobhunter2.app.presentation.applications.sections
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant

/** Spec 003, FR-17…FR-19 and FR-27. */
class ApplicationsScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A date of another year has a year in its text. */
    private val today = LocalDate(Clock.System.today().year, 6, 15)
    private val refreshed = Instant.parse("$today" + "T10:20:00Z")
    private val intents = mutableListOf<ApplicationsIntent>()
    private val opened = mutableListOf<String>()
    private var pasted = 0
    private var signIns = 0
    private var state by mutableStateOf(ApplicationsState(today = today))
    private var isShown = false

    /** AC-26. */
    @Test
    fun finishedApplicationsAreHiddenUntilTheUserOpensThem() {
        show(
            Section(SectionKind.TODAY, listOf(row("a", "Android Lead", ApplicationStatus.APPLIED, step = today))),
            Section(SectionKind.FINISHED, listOf(row("b", "Mobile Developer", ApplicationStatus.REJECTED))),
        )
        rule.onNode(hasText("Сегодня") and hasText("1")).assertIsDisplayed()
        node("Android Lead").assertTextContains("Отклик отправлен").assertTextContains("сегодня").performClick()
        assertEquals(listOf("a"), opened)
        none("Mobile Developer")
        rule.onNodeWithText("Завершены").performClick()
        node("Mobile Developer").assertTextContains("Отказ").assertIsDisplayed()
        rule.onNodeWithText("Завершены").performClick()
        none("Mobile Developer")
    }

    @Test
    fun whatIsNewAtTheTopIsVisible() {
        val old = List(20) { row("$it", "Old $it", ApplicationStatus.APPLIED) }
        show(Section(SectionKind.ACTIVE, old))
        show(state.copy(failure = ApiFailure.ServerSilent))
        rule.onNodeWithText("Нет связи с сервером", substring = true).assertIsDisplayed()
        show(state.copy(failure = null))
        val new = Section(SectionKind.TODAY, List(20) { row("n$it", "New $it", ApplicationStatus.APPLIED, today) })
        show(new, Section(SectionKind.ACTIVE, old))
        rule.onNodeWithText("Сегодня").assertIsDisplayed()
        rule.onNodeWithText("New 0").assertIsDisplayed()
        // The place of a user who reads the list does not change.
        node("Old 10")
        show(
            new.copy(rows = new.rows + row("n", "New", ApplicationStatus.APPLIED, today)),
            Section(SectionKind.ACTIVE, old),
        )
        rule.onNodeWithText("Old 10").assertIsDisplayed()
    }

    /** AC-43 and AC-51. */
    @Test
    fun aRowSaysTheVerdictOrTheStatus() {
        val stop = summary("stop").copy(verdict = Verdict.STOP, stopCount = 2)
        val closed = summary("closed").copy(status = VacancyStatus.PAGE_UNAVAILABLE, reason = PageProblem.BLOCKED)
        val date = today.minus(DatePeriod(days = 1))
        show(
            Section(SectionKind.TODAY, listOf(row("offer", "offer", ApplicationStatus.OFFER, step = date))),
            Section(
                SectionKind.DECIDING,
                listOf(
                    deciding(stop),
                    deciding(summary("clarify").copy(verdict = Verdict.CLARIFY)),
                    deciding(summary("fit").copy(verdict = Verdict.FIT)),
                    deciding(summary("no criteria")),
                    deciding(closed),
                    deciding(summary("running").copy(status = VacancyStatus.PROCESSING)),
                    deciding(summary("article").copy(status = VacancyStatus.NOT_A_VACANCY)),
                    deciding(summary("german").copy(status = VacancyStatus.UNSUPPORTED_LANGUAGE)),
                    deciding(summary("failed").copy(status = VacancyStatus.FAILED)),
                ),
            ),
            Section(SectionKind.ACTIVE, listOf(row("wait", "wait", ApplicationStatus.INTERVIEW, step = null))),
        )
        val words =
            mapOf(
                "stop" to "Стоп-факторы: 2",
                "clarify" to "Нужно уточнить",
                "fit" to "Стоп-факторов нет",
                "closed" to "Сайт не отдал страницу",
                "running" to "Разбираю",
                "article" to "Это не похоже на вакансию",
                "german" to "Разбираю только английский и польский",
                "failed" to "Разбор не удался",
                "wait" to "без даты",
            )
        node("offer").assertTextContains("Оффер").assertTextContains("14 июня")
        for ((title, text) in words) node(title).assertTextContains(text, substring = true)
    }

    /** Spec 004, AC-40. */
    @Test
    fun anOldVerdictIsNotShown() {
        val row = deciding(summary("old").copy(verdict = Verdict.STOP, stopCount = 2))
        show(Section(SectionKind.DECIDING, listOf(row.copy(isOutdated = true))))
        node("old").assertTextContains("Обновляю")
        none("Стоп-факторы: 2")
    }

    @Test
    fun anUnsentVacancyIsInTheList() {
        val row = ListRow.Unsent("k", "Android Developer", OutgoingStatus.NO_NETWORK, refreshed)
        show(Section(SectionKind.DECIDING, listOf(row)))
        node("Android Developer").assertTextContains("Отправлю, когда появится сеть.").performClick()
        assertEquals(listOf("k"), opened)
    }

    /** AC-27. */
    @Test
    fun withoutApplicationsTheScreenExplainsWhatToDo() {
        show()
        rule.onNodeWithText("Поделитесь первой вакансией").assertIsDisplayed()
        rule.onNodeWithText("Вставить текст").performClick()
        assertEquals(1, pasted)
    }

    /** AC-56. */
    @Test
    fun aListThatHasNeverComeIsAnError() {
        show(ApplicationsState(emptyList(), today, failure = ApiFailure.ServerSilent))
        none("Поделитесь первой вакансией")
        rule.onNodeWithText("Попробовать ещё раз").performClick()
        assertEquals(listOf<ApplicationsIntent>(ApplicationsIntent.Refresh), intents)
        // A vacancy can be added without a network too.
        rule.onNodeWithText("Добавить").performClick()
        assertEquals(1, pasted)
    }

    /** AC-44. */
    @Test
    fun withoutANetworkTheListHasItsTime() {
        val section = Section(SectionKind.DECIDING, listOf(deciding(summary("fit"))))
        show(ApplicationsState(listOf(section), today, refreshed, ApiFailure.ServerSilent))
        rule.onNodeWithText("Нет связи с сервером. Обновлено 15 июня", substring = true).assertIsDisplayed()
        rule.onNode(hasScrollAction()).performTouchInput { swipeDown() }
        rule.waitForIdle()
        assertEquals(listOf<ApplicationsIntent>(ApplicationsIntent.Refresh), intents)
        node("fit").assertIsDisplayed()
    }

    @Test
    fun theEndOfTheSessionLeadsToTheSignIn() {
        val section = Section(SectionKind.DECIDING, listOf(deciding(summary("fit"))))
        show(ApplicationsState(listOf(section), today, refreshed, ApiFailure.SessionEnded))
        rule.onNodeWithText("Войти").performClick()
        assertEquals(1, signIns)
    }

    /** AC-38. */
    @Test
    fun aGermanPhoneShowsEnglish() {
        val row = deciding(summary("stop").copy(verdict = Verdict.STOP, stopCount = 1))
        show(ApplicationsState(listOf(Section(SectionKind.DECIDING, listOf(row))), today, refreshed), "de")
        rule.onNodeWithText("Deciding").assertIsDisplayed()
        node("stop").assertTextContains("1 dealbreaker")
    }

    private fun summary(title: String) = VacancySummary(VacancyStatus.DONE, title = title, createdAt = refreshed)

    private fun deciding(vacancy: VacancySummary) = row(vacancy.title!!, ApplicationStatus.DECIDING, null, vacancy)

    private fun row(id: String, title: String, status: ApplicationStatus, step: LocalDate? = null) =
        row(id, status, step, summary(title))

    private fun row(id: String, status: ApplicationStatus, step: LocalDate?, vacancy: VacancySummary) =
        ListRow.Saved(ApplicationSummary(id, Application(status, refreshed, step), vacancy))

    private fun show(vararg sections: Section) = show(ApplicationsState(sections.toList(), today, refreshed))

    private fun show(newState: ApplicationsState, language: String = "ru") {
        state = newState
        if (!isShown) {
            isShown = true
            rule.setContent {
                InLanguage(language) {
                    ApplicationsContent(
                        state = state,
                        onIntent = { intents += it },
                        onPaste = { pasted++ },
                        onSignIn = { signIns++ },
                        onOpen = { opened += it.key },
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    /** A row is one phrase for TalkBack. */
    private fun node(title: String) =
        rule.run {
            onNode(hasScrollAction()).performScrollToNode(hasText(title))
            onNodeWithText(title)
        }

    private fun none(text: String) = rule.onAllNodesWithText(text, substring = true).assertCountEquals(0)
}

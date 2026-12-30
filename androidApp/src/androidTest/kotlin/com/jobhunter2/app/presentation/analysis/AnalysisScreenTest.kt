package com.jobhunter2.app.presentation.analysis

import android.content.ClipboardManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.jobhunter2.analysis.ChoiceFact
import com.jobhunter2.analysis.ContractFact
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.RateAnswer
import com.jobhunter2.analysis.RateFact
import com.jobhunter2.analysis.Region
import com.jobhunter2.analysis.StopFactor
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.PageProblem
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancySummary
import com.jobhunter2.app.InLanguage
import com.jobhunter2.app.R
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.applications.today
import com.jobhunter2.app.presentation.analysis.AnalysisIntent
import com.jobhunter2.app.presentation.analysis.AnalysisState
import com.jobhunter2.app.presentation.analysis.Decision
import com.jobhunter2.app.presentation.ui.withLanguage
import kotlinx.datetime.LocalDate
import org.junit.Rule
import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant

/** What a person sees for every answer of the server (spec 003, FR-3 to FR-10). The texts are invented. */
class AnalysisScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(AnalysisState())
    private val intents = mutableListOf<AnalysisIntent>()
    private val opened = mutableListOf<String>()
    private var criteriaOpened = 0

    private val quote = "Office in Gdansk <b>2 days</b>, see https://evil.example/now"
    private val stopped =
        Vacancy(
            id = "v1",
            status = VacancyStatus.DONE,
            title = "Android <i>Lead</i>",
            company = "Example https://company.example",
            verdict = Verdict.STOP,
            facts =
                Facts(
                    workMode = ChoiceFact(WorkMode.HYBRID, quote),
                    region = ChoiceFact(Region.EUROPE, "Anywhere in the EU", unverified = true),
                    contract = ContractFact(setOf(ContractType.EMPLOYMENT), "Umowa o pracę"),
                    rate = RateFact(RateAnswer.STATED, 100.0, 120.0, Currency.PLN, Period.HOUR, "100-120 PLN/h"),
                ),
            stopFactors =
                listOf(
                    StopFactor(Field.WORK_MODE, listOf("remote")),
                    StopFactor(Field.CONTRACT, listOf("b2b")),
                ),
            questions = listOf(Field.CONTRACT, Field.RATE),
            text = "First line\n$quote\nLast line",
            sourceUrl = "https://jobs.example/very/long/path?tracking=1",
            analyzedAt = thisYear("12-25"),
        )

    /** AC-5, AC-7, AC-40. */
    @Test
    fun aStopShowsTheCriterionTheFactAndTheQuote() {
        show(stopped)
        text("Стоп-факторы: 2")
        text("Вакансия нарушает ваши критерии")
        // One card is one phrase for TalkBack.
        rule
            .onNode(hasText("Ваш критерий") and hasText("Гибрид"))
            .performScrollTo()
            .assertTextContains("Формат работы")
            .assertTextContains("Удалённо")
            .assertTextContains(quote)
        rule
            .onNode(hasText("Ваш критерий") and hasText("Трудовой договор"))
            .performScrollTo()
            .assertTextContains("B2B")
            .assertTextContains("Umowa o pracę")
        rule
            .onNode(hasText("Регион") and hasText("Европа"))
            .performScrollTo()
            .assertTextContains("Цитаты нет в тексте, проверьте сами")
        none("Anywhere in the EU")
        rule.onNode(hasText("Ставка") and hasText("100–120 PLN в час")).performScrollTo().assertIsDisplayed()
        rule.onNode(hasText("Вторая работа") and hasText("В тексте не указано")).performScrollTo().assertIsDisplayed()
    }

    /** Spec 004, AC-10 and AC-36. */
    @Test
    fun anOldVerdictIsNotShown() {
        show(AnalysisState(stopped, isOutdated = true))
        text("Обновляю")
        none("Стоп-факторы: 2")
        none("Ваш критерий")
        none("Спросите рекрутера")
        text("Что сказано в вакансии")
        show(AnalysisState(stopped, ApiFailure.ServerSilent, isOutdated = true))
        text(R.string.failure_server_silent)
        none("Стоп-факторы: 2")
        show(AnalysisState(stopped))
        none("Обновляю")
        text("Стоп-факторы: 2")
    }

    /** AC-13. */
    @Test
    fun theTextOfAVacancyIsOnlyText() {
        show(stopped)
        rule.onNodeWithText("Android <i>Lead</i>").performClick()
        rule.onNodeWithText("Example https://company.example").performClick()
        rule.onNode(hasText("Ваш критерий") and hasText(quote)).performScrollTo().performClick()
        text("Прочитанный текст").performClick()
        rule.onNodeWithText(quote).assertIsDisplayed().performClick()
        rule.onNodeWithText("Last line").assertIsDisplayed()
        assertEquals(emptyList<String>(), opened)

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        none("https://jobs.example/very/long/path?tracking=1")
        text("Открыть страницу").performClick()
        assertEquals(listOf("https://jobs.example/very/long/path?tracking=1"), opened)
    }

    @Test
    fun onlyWebPagesCanBeOpened() {
        for (link in listOf(
            "intent://x#Intent;end",
            "file:///data/x",
            "javascript:alert(1)",
            "tel:112",
            "https://",
            null,
        )) {
            show(stopped.copy(sourceUrl = link))
            none("Открыть страницу")
        }
        text("Текст вставлен 25 декабря")
    }

    /** AC-10. */
    @Test
    fun questionsAreShownInRussianAndCopiedInEnglish() {
        show(stopped)
        text("Какой тип контракта: B2B или трудовой договор?")
        text("Какая вилка ставки, в час или в месяц?")
        text("Скопировать на английском").performClick()
        rule.waitForIdle()
        val clipboard = rule.activity.getSystemService(ClipboardManager::class.java)
        val copied = rule.runOnUiThread { clipboard.primaryClip?.getItemAt(0)?.text }
        assertEquals(
            "What type of contract do you offer: B2B or employment?\nWhat is the rate range, per hour or per month?",
            copied.toString(),
        )
        // Newer systems show the copy themselves.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) rule.onNodeWithText("Скопировано").assertIsDisplayed()
    }

    /** AC-6. */
    @Test
    fun aFitDoesNotPromiseTooMuch() {
        show(stopped.copy(verdict = Verdict.FIT, stopFactors = emptyList(), questions = emptyList()))
        text("Стоп-факторов нет")
        text("Навыки с CV ещё не сравнены", substring = true)
        none("подходит", substring = true)
        none("Спросите рекрутера")
        show(stopped.copy(verdict = Verdict.CLARIFY, stopFactors = emptyList()))
        text("Нужно уточнить")
        text("Спросите рекрутера")
    }

    @Test
    fun withoutCriteriaThereAreFactsAndAWayToTheCriteria() {
        show(stopped.copy(verdict = null, stopFactors = null, questions = null))
        text("Вердикта пока нет")
        text("Заполнить критерии").performClick()
        assertEquals(1, criteriaOpened)
        text("Что сказано в вакансии")
    }

    /** AC-4. */
    @Test
    fun everyStatusHasItsOwnWordsAndActions() {
        val words =
            mapOf(
                VacancyStatus.PROCESSING to listOf("Разбираю вакансию"),
                VacancyStatus.DONE to listOf("Стоп-факторы: 2"),
                VacancyStatus.NOT_A_VACANCY to listOf("Это не похоже на вакансию", "Вставить другой текст", "Удалить"),
                VacancyStatus.UNSUPPORTED_LANGUAGE to
                    listOf("Разбираю только английский и польский", "Вставить другой текст", "Удалить"),
                VacancyStatus.FAILED to listOf("Разбор не удался", "Повторить", "Удалить"),
                VacancyStatus.PAGE_UNAVAILABLE to
                    listOf("Не получилось прочитать страницу", "Открыть страницу", "Разобрать текст"),
            )
        assertEquals(VacancyStatus.entries.toSet(), words.keys)
        for ((status, expected) in words) {
            show(if (status == VacancyStatus.DONE) stopped else other(status))
            expected.forEach { text(it) }
            rule.onNodeWithContentDescription("Ещё").performClick()
            rule.onAllNodesWithText("Удалить").onLast().performClick()
            rule.onNodeWithText("Удалить вакансию?").assertIsDisplayed()
            rule.onNodeWithText("Отмена").performClick()
        }
        show(AnalysisState(other(VacancyStatus.PROCESSING), isLate = true))
        text("Разбор идёт дольше обычного")
    }

    /** AC-8, AC-9. */
    @Test
    fun everyReasonOfAPageHasItsOwnWordsAndAField() {
        val words =
            mapOf(
                PageProblem.BLOCKED to "Сайт не отдал страницу",
                PageProblem.FORBIDDEN_BY_SITE to "Сайт запрещает программам читать эту страницу",
                PageProblem.NOT_FOUND to "Страницы нет. Вакансия, скорее всего, закрыта",
                PageProblem.SITE_ERROR to "Сайт не ответил",
                PageProblem.BAD_LINK to "Такого адреса нет",
                PageProblem.UNSUPPORTED_CONTENT to "По ссылке файл, а не страница",
                PageProblem.TOO_LARGE to "Страница слишком большая",
                PageProblem.NO_TEXT to "На странице нет текста вакансии",
                null to "Не получилось прочитать страницу",
            )
        assertEquals(PageProblem.entries.toSet(), words.keys.filterNotNull().toSet())
        for ((reason, title) in words) {
            show(other(VacancyStatus.PAGE_UNAVAILABLE).copy(reason = reason))
            text(title)
            rule.onNode(hasSetTextAction()).performScrollTo().assertIsDisplayed()
            if (reason != PageProblem.SITE_ERROR) none("Попробовать ещё раз")
        }
        show(other(VacancyStatus.PAGE_UNAVAILABLE).copy(reason = PageProblem.SITE_ERROR))
        text("Попробовать ещё раз").performClick()
        assertEquals(listOf<AnalysisIntent>(AnalysisIntent.Repeat), intents)
    }

    /** AC-12, AC-48, AC-49. */
    @Test
    fun theTextStaysInTheFieldUntilTheServerTakesIt() {
        val vacancy = other(VacancyStatus.PAGE_UNAVAILABLE)
        show(vacancy)
        text("Разобрать текст").assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextInput("Android developer")
        text("Разобрать текст").assertIsEnabled().performClick()
        assertEquals(listOf<AnalysisIntent>(AnalysisIntent.Replace("Android developer")), intents)

        for (failure in listOf(ApiFailure.LimitReached(), ApiFailure.TextTooShort, ApiFailure.ServerSilent)) {
            show(AnalysisState(vacancy))
            rule.onNodeWithText("Не получилось прочитать страницу").performScrollTo()
            show(AnalysisState(vacancy, failure))
            // Nobody scrolls to find out what has happened.
            rule.onNodeWithText("Разобрать текст").assertIsDisplayed()
            rule.onNode(hasSetTextAction()).assertTextContains("Android developer")
            text("Разобрать текст").assertIsEnabled()
        }
        rule.onNodeWithText("Сервер не отвечает", substring = true).assertIsDisplayed()

        show(other(VacancyStatus.PROCESSING))
        text("Разбираю вакансию")
        show(vacancy)
        text("Разобрать текст").assertIsNotEnabled()
    }

    @Test
    fun anotherTextReplacesAReadyAnalysis() {
        show(stopped)
        rule.onNodeWithContentDescription("Ещё").performClick()
        rule.onNodeWithText("Вставить другой текст").performClick()
        none("Стоп-факторы: 2")
        rule.onNode(hasSetTextAction()).performTextInput("Android developer")
        // Back returns to the analysis, the text waits.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        text("Стоп-факторы: 2")
        rule.onNodeWithContentDescription("Ещё").performClick()
        rule.onNodeWithText("Вставить другой текст").performClick()
        text("Разобрать текст").performClick()
        assertEquals(listOf<AnalysisIntent>(AnalysisIntent.Replace("Android developer")), intents)
        // The analysis was so quick that the app has never seen it run.
        show(stopped.copy(verdict = Verdict.FIT, text = "Android developer"))
        text("Стоп-факторов нет")
    }

    @Test
    fun aVacancyIsDeletedOnlyAfterAQuestion() {
        show(other(VacancyStatus.NOT_A_VACANCY))
        text("Удалить").performClick()
        text("Удалить вакансию?", scroll = false)
        rule.onNodeWithText("Отмена").performClick()
        assertEquals(emptyList<AnalysisIntent>(), intents)
        text("Удалить").performClick()
        rule.onAllNodesWithText("Удалить").onLast().performClick()
        assertEquals(listOf<AnalysisIntent>(AnalysisIntent.Delete), intents)
    }

    @Test
    fun aFailureOfAReadyAnalysisIsVisible() {
        show(stopped)
        text("Открыть страницу")
        show(AnalysisState(stopped, ApiFailure.ServerSilent))
        rule.onNodeWithText("Сервер не отвечает", substring = true).assertIsDisplayed()
        text("Стоп-факторы: 2")
    }

    /** AC-14. */
    @Test
    fun aDecisionThatIsAlreadyMadeIsAtTheTop() {
        val words =
            mapOf(
                ApplicationStatus.APPLIED to "Отклик отправлен",
                ApplicationStatus.INTERVIEW to "Собеседование",
                ApplicationStatus.OFFER to "Оффер",
                ApplicationStatus.REJECTED to "Отказ",
                ApplicationStatus.SKIPPED to "Пропущено",
            )
        for ((status, title) in words) {
            show(decided(Application(status, thisYear("12-03"))))
            rule.onNode(hasText(title) and hasText("3 декабря")).assertIsDisplayed()
            none("Отметить отклик")
        }
        show(decided(Application(ApplicationStatus.DECIDING, thisYear("12-03"))))
        none("3 декабря")
    }

    /** AC-16 and AC-17. */
    @Test
    fun aDecisionIsOneTapAndCanBeTakenBack() {
        val old = Application(ApplicationStatus.DECIDING, thisYear("12-03"))
        show(decided(old))
        rule.onNodeWithText("Пропустить").assertIsDisplayed().performClick()
        rule.onNodeWithText("Отметить отклик").assertIsDisplayed().performClick()
        assertEquals(
            listOf(ApplicationStatus.SKIPPED, ApplicationStatus.APPLIED).map { AnalysisIntent.Decide(it) },
            intents.toList<AnalysisIntent>(),
        )
        intents.clear()
        show(decided(old).copy(decision = Decision(old, ApplicationStatus.SKIPPED)))
        rule.onNodeWithText("Пропущено").assertIsDisplayed()
        rule.onNodeWithText("Вернуть").performClick()
        rule.waitForIdle()
        assertEquals(listOf<AnalysisIntent>(AnalysisIntent.Undo), intents)
        // Without a verdict there is nothing to decide about.
        show(AnalysisState(other(VacancyStatus.PROCESSING), summary = decided(old).summary))
        none("Отметить отклик")
    }

    /** AC-41. */
    @Test
    fun anyStatusCanFollowAnyOther() {
        show(decided(Application(ApplicationStatus.REJECTED, thisYear("12-03"))))
        none("Выбрать дату следующего шага")
        rule.onNodeWithText("Сменить").performClick()
        for (title in listOf(
            "Решаю",
            "Отклик отправлен",
            "Оффер",
            "Пропущено",
        )) {
            rule.onNodeWithText(title).assertExists()
        }
        rule.onNodeWithText("Собеседование").performClick()
        assertEquals(listOf<AnalysisIntent>(AnalysisIntent.ChangeStatus(ApplicationStatus.INTERVIEW)), intents)
    }

    /** AC-18. */
    @Test
    fun theDateCanBeChangedAndRemoved() {
        val changed = Instant.parse("2026-12-25T10:00:00Z")
        val application = Application(ApplicationStatus.APPLIED, changed, LocalDate(2026, 12, 28))
        show(decided(application), today = LocalDate(2026, 12, 25))
        rule.onNodeWithText("Следующий шаг 28 декабря", substring = true).performScrollTo().assertIsDisplayed()
        none("Через 7 дней после отклика")
        text("Убрать").performClick()
        text("Изменить").performClick()
        // The past cannot be a next step.
        rule.onNodeWithText("24 декабря", substring = true).assertIsNotEnabled()
        rule.onNodeWithText("30 декабря", substring = true).performClick()
        rule.onNodeWithText("Выбрать").performClick()
        assertEquals(
            listOf(null, LocalDate(2026, 12, 30)).map { AnalysisIntent.ChangeStep(it) },
            intents.toList<AnalysisIntent>(),
        )
        show(decided(application.copy(nextStepOn = LocalDate(2027, 1, 1))), today = LocalDate(2026, 12, 25))
        text("Через 7 дней после отклика")
    }

    /** AC-67 and AC-31. */
    @Test
    fun theDateSaysIfAReminderWillCome() {
        val step = Application(ApplicationStatus.OFFER, thisYear("12-03"), LocalDate(2026, 12, 28))
        val today = LocalDate(2026, 12, 25)
        val ahead = decided(step).copy(isReminderAhead = true)
        show(ahead, today = today)
        rule.onNodeWithText("Напомню 28 декабря", substring = true).assertIsDisplayed()
        none("Уведомления выключены")
        canRemind = false
        rule.onNodeWithText("Следующий шаг 28 декабря", substring = true).assertIsDisplayed()
        text("Уведомления выключены")
        text("Включить")
        // The reminder has come already, so there is nothing to turn on.
        show(decided(step), today = today)
        none("Уведомления выключены")
        canRemind = true
        rule.onNodeWithText("Следующий шаг 28 декабря", substring = true).assertIsDisplayed()
    }

    /** AC-38: the calendar takes its language from the system. */
    @Test
    fun theCalendarHasTheLanguageOfTheApp() {
        val application = Application(ApplicationStatus.INTERVIEW, thisYear("12-03"))
        show(decided(application), "de", LocalDate(2026, 12, 25))
        text("Choose the date of the next step").performClick()
        rule.onNodeWithText("December 24", substring = true).assertExists()
        none("Dezember", substring = true)
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<AnalysisIntent>(), intents)
    }

    /** FR-15. */
    @Test
    fun aNoteIsWrittenAndHasALimit() {
        show(decided(Application(ApplicationStatus.DECIDING, thisYear("12-03"))))
        rule.onNodeWithContentDescription("Ещё").performClick()
        rule.onNodeWithText("Добавить заметку").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("Спросить о команде")
        // The analysis can end meanwhile.
        show(state.copy(vacancy = stopped.copy(status = VacancyStatus.PROCESSING)))
        text("Сохранить").performClick()
        assertEquals(listOf<AnalysisIntent>(AnalysisIntent.ChangeNote("Спросить о команде")), intents)

        show(decided(Application(ApplicationStatus.APPLIED, thisYear("12-03"), note = "Спросить о команде")))
        rule.onNode(hasText("Заметка") and hasText("Спросить о команде")).performScrollTo().assertIsDisplayed()
        text("Изменить").performClick()
        rule
            .onNode(
                hasSetTextAction(),
            ).assertTextContains("Спросить о команде")
            .performTextReplacement("я".repeat(2_001))
        text("Сохранить").assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextReplacement("я".repeat(2_000))
        text("Сохранить").assertIsEnabled()
    }

    /** AC-57. */
    @Test
    fun anAnalysisThatWasNeverOpenedWaitsForTheNetwork() {
        val summary = decided(Application(ApplicationStatus.APPLIED, thisYear("12-03"))).summary
        show(AnalysisState(failure = ApiFailure.ServerSilent, isOffline = true, summary = summary))
        text("Android <i>Lead</i>")
        text("Загрузится, когда появится сеть")
        text("Сменить").assertHasClickAction()
        none("Сервер не отвечает", substring = true)
        show(state.copy(isOffline = false))
        text("Сервер не отвечает", substring = true)
    }

    /** AC-39. */
    @Test
    fun anAnswerOfANewerServerAsksToUpdateAndCanBeDeleted() {
        show(AnalysisState(failure = ApiFailure.AppOutdated))
        text(R.string.failure_app_outdated)
        text("Удалить").assertHasClickAction()
    }

    /** AC-38: not the language of the system, but English. */
    @Test
    fun aGermanPhoneShowsEnglish() {
        show(stopped, language = "de")
        text("2 dealbreakers")
        text("jobs.example, December 25")
    }

    /** A date of another year has a year in its text. */
    private fun thisYear(day: String) = Instant.parse("${Clock.System.today().year}-${day}T10:20:00Z")

    private fun other(status: VacancyStatus) = Vacancy(id = "v1", status = status, sourceUrl = "https://jobs.example/1")

    private fun decided(application: Application) =
        AnalysisState(
            vacancy = stopped,
            summary =
                ApplicationSummary(
                    id = "v1",
                    application = application,
                    vacancy = VacancySummary(VacancyStatus.DONE, title = stopped.title, createdAt = thisYear("12-03")),
                ),
        )

    private fun show(vacancy: Vacancy, language: String = "ru") = show(AnalysisState(vacancy), language)

    private var isShown = false
    private var canRemind by mutableStateOf(true)

    private fun show(newState: AnalysisState, language: String = "ru", today: LocalDate = Clock.System.today()) {
        state = newState
        if (!isShown) {
            isShown = true
            rule.setContent {
                InLanguage(language) {
                    WithBrowser {
                        AnalysisContent(
                            state = state,
                            onIntent = { intents += it },
                            onBack = {},
                            onSignIn = {},
                            onCriteria = { criteriaOpened++ },
                            onCv = { },
                            canRemind = canRemind,
                            today = today,
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    @Composable
    private fun WithBrowser(content: @Composable () -> Unit) {
        val browser =
            object : UriHandler {
                override fun openUri(uri: String) {
                    opened += uri
                }
            }
        CompositionLocalProvider(LocalUriHandler provides browser) { content() }
    }

    private fun text(text: String, substring: Boolean = false, scroll: Boolean = true) =
        rule.onAllNodesWithText(text, substring = substring).onLast().apply {
            if (scroll) performScrollTo()
            assertIsDisplayed()
        }

    private fun text(
        @StringRes id: Int,
    ) = text(rule.activity.withLanguage(Locale.forLanguageTag("ru")).getString(id))

    private fun none(text: String, substring: Boolean = false) =
        rule.onAllNodesWithText(text, substring = substring).assertCountEquals(0)
}

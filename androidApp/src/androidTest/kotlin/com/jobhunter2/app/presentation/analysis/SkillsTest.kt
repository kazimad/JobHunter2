package com.jobhunter2.app.presentation.analysis

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasNoClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.jobhunter2.analysis.ChoiceFact
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.analysis.Requirement
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.CvMatch
import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.NoMatchReason
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.InLanguage
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.applications.withoutCvQuotes
import com.jobhunter2.app.presentation.analysis.AnalysisIntent
import com.jobhunter2.app.presentation.analysis.AnalysisState
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The comparison with the CV on the screen of an analysis (spec 006, FR-28 to FR-32). The texts are invented. */
class SkillsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(AnalysisState())
    private val intents = mutableListOf<AnalysisIntent>()
    private var cvOpened = 0

    private val rows =
        listOf(
            must(MatchAnswer.MISSING, "integration", phrase = "Tests: unit, integration, UI"),
            must(MatchAnswer.MISSING, "Rust").copy(unverified = true),
            must(MatchAnswer.PARTIAL, "GitLab CI", "set up GitHub Actions"),
            must(MatchAnswer.HAVE, "Kotlin", "Kotlin since 2019", "Kotlin and Room"),
            must(MatchAnswer.HAVE, "Room", cvQuote = null),
            Requirement(Importance.NICE, MatchAnswer.MISSING, "Bluetooth LE"),
            Requirement(Importance.NICE, MatchAnswer.HAVE, "Flutter", "two Flutter apps"),
        )
    private val done = CvMatch(MatchStatus.DONE, requirements = rows)

    /** AC-34. */
    @Test
    fun everyStateHasItsOwnWordsAndButton() {
        val old = rows.take(1)
        val states =
            listOf(
                CvMatch(MatchStatus.PROCESSING) to listOf("Сравниваю с CV"),
                CvMatch(MatchStatus.PROCESSING, outdated = true, requirements = old) to
                    listOf("Сравниваю с CV", "CV изменилось после сравнения", "integration"),
                CvMatch(MatchStatus.DONE, requirements = old) to listOf("Обязательные: 1 нет", "integration"),
                CvMatch(MatchStatus.DONE, outdated = true, requirements = old) to
                    listOf("CV изменилось после сравнения", "Сравнить заново", "integration"),
                CvMatch(MatchStatus.DONE, requirements = emptyList()) to listOf("Вакансия не называет требований"),
                CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.STOP_FACTOR) to
                    listOf("Есть стоп-фактор, поэтому сравнение не началось само", "Сравнить с CV"),
                CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.LIMIT_REACHED) to
                    listOf("Лимит на сегодня исчерпан.", "Сравнить с CV"),
                CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.NO_CRITERIA) to
                    listOf("Сравнения с CV ещё не было", "Сравнить с CV"),
                CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.NOT_REQUESTED) to
                    listOf("Сравнения с CV ещё не было", "Сравнить с CV"),
                CvMatch(MatchStatus.NOT_STARTED) to listOf("Сравнения с CV ещё не было", "Сравнить с CV"),
                CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.NO_CV) to
                    listOf("Добавьте CV, чтобы сравнить навыки", "Добавить CV"),
                CvMatch(MatchStatus.FAILED) to listOf("Сравнить не получилось", "Повторить"),
                CvMatch(MatchStatus.FAILED, outdated = true, requirements = old) to
                    listOf("Сравнить не получилось", "Повторить", "CV изменилось после сравнения", "integration"),
            )
        assertEquals(MatchStatus.entries.toSet(), states.map { it.first.status }.toSet())
        assertEquals(NoMatchReason.entries.toSet() + null, states.map { it.first.reason }.toSet())
        val buttons = setOf("Сравнить с CV", "Сравнить заново", "Повторить", "Добавить CV")
        for ((match, words) in states) {
            show(match)
            text("Навыки")
            words.forEach { text(it) }
            for (button in buttons) {
                if (button !in words) none(button) else text(button).assertHasClickAction()
            }
        }
        assertEquals(0, intents.size)
        for (button in buttons - "Добавить CV") {
            show(states.last { button in it.second }.first)
            text(button).performClick()
            assertEquals(AnalysisIntent.Compare, intents.last())
        }
        assertEquals(3, intents.size)
        show(CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.NO_CV))
        text("Добавить CV").performClick()
        assertEquals(3 to 1, intents.size to cvOpened)
    }

    /** An old server does not know the comparison, and a reason can depend on the criteria that are changing. */
    @Test
    fun withoutAnAnswerThereIsNoBlock() {
        show(null)
        none("Навыки")
        val stopped = CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.STOP_FACTOR)
        show(AnalysisState(vacancy(stopped), isOutdated = true))
        none("Навыки")
        show(AnalysisState(vacancy(done), isOutdated = true))
        text("Навыки")
        text("GitLab CI")
    }

    /** AC-35. */
    @Test
    fun theGapsComeFirstAndThePlusesAreFolded() {
        show(done)
        text("Обязательные: 2 есть, 1 частично, 2 нет")
        text("Желательные: 1 из 2")
        val places =
            listOf("integration", "Rust", "GitLab CI", "Kotlin", "Room", "Желательные").map {
                rule.onNodeWithText(it).getUnclippedBoundsInRoot().top
            }
        assertEquals(places.sorted(), places)
        // Every answer has a word, not only a colour.
        row("integration").assert(hasText("Нет в CV"))
        row("GitLab CI").assert(hasText("Частично"))
        row("Kotlin").assert(hasText("Есть"))
        row("Rust").assert(hasText("Не нашёл подтверждения в CV, проверьте сами"))
        // It has nothing more to say.
        row("Rust").assert(hasNoClickAction())

        none("Flutter")
        rule
            .onNodeWithText("Желательные")
            .performScrollTo()
            .assert(isFolded(true))
            .performClick()
        rule.onNodeWithText("Желательные").assert(isFolded(false))
        row("Flutter").performScrollTo().assert(hasText("Есть"))
        row("Bluetooth LE").assert(hasText("Нет в CV"))
        none("подходит", substring = true)
        none("%", substring = true)
    }

    /** AC-35, AC-39 and AC-22. */
    @Test
    fun aTapShowsThePhraseAndTheQuote() {
        show(done)
        none("Tests: unit, integration, UI")
        none("Kotlin since 2019")
        row("integration").performScrollTo().assert(isFolded(true)).performClick()
        row("integration").assert(isFolded(false)).assert(hasContentDescription("Цитата: Tests: unit, integration, UI"))
        none("В CV")
        row("Kotlin").performScrollTo().performClick()
        row("Kotlin").assert(hasContentDescription("Цитата: Kotlin and Room"))
        row("Kotlin").assert(hasText("В вакансии")).assert(hasText("В CV"))
        row("Kotlin").assert(hasContentDescription("Цитата: Kotlin since 2019"))
        row("Room").performScrollTo().performClick()
        row("Room").assert(hasText("Этих слов в CV больше нет"))

        // The same rows without a network: they stay open.
        show(AnalysisState(vacancy(done.withoutCvQuotes())))
        row("Kotlin").assert(hasText("Загрузится, когда появится сеть"))
        row("Room").assert(hasText("Загрузится, когда появится сеть"))
        none("Kotlin since 2019")
        row("Kotlin").performScrollTo().performClick()
        row("Kotlin").assert(isFolded(true))
    }

    /** AC-36. */
    @Test
    fun aReadyComparisonReplacesTheNoteUnderTheVerdict() {
        val note = "Навыки с CV ещё не сравнены"
        show(CvMatch(MatchStatus.PROCESSING))
        text("Стоп-факторов нет")
        text(note, substring = true)
        show(done)
        text("Стоп-факторов нет")
        none(note, substring = true)
        none("подходит", substring = true)
    }

    /** AC-44. */
    @Test
    fun aFailureIsNextToTheButton() {
        val stopped = CvMatch(MatchStatus.NOT_STARTED, NoMatchReason.STOP_FACTOR)
        show(AnalysisState(vacancy(stopped), matchFailure = ApiFailure.LimitReached()))
        text("Лимит на сегодня исчерпан.")
        text("Сравнить с CV")
        // The phone waits for a network, and the comparison goes on.
        show(AnalysisState(vacancy(CvMatch(MatchStatus.PROCESSING)), matchFailure = ApiFailure.ServerSilent))
        text("Загрузится, когда появится сеть")
        none("Сравниваю с CV")
        none("Сервер не отвечает. Проверьте интернет.")
    }

    /** AC-45. */
    @Test
    fun aResultDoesNotMoveWhatTheUserReads() {
        val long = done.copy(requirements = rows + (1..12).map { must(MatchAnswer.HAVE, "Skill $it", "skill") })
        show(CvMatch(MatchStatus.PROCESSING))
        val fact = rule.onNodeWithText("Прочитанный текст").performScrollTo()
        none("Kotlin")
        val before = fact.getUnclippedBoundsInRoot().top
        show(long)
        rule.onNodeWithText("Skill 12").assertExists()
        val moved = abs((fact.getUnclippedBoundsInRoot().top - before).value)
        assertTrue(moved < 1.5f, "$moved dp")

        // The end of the list is still on the screen, and the words above it go away.
        show(long.copy(status = MatchStatus.PROCESSING))
        rule.onNodeWithText("Skill 12").performScrollTo()
        val place = fact.getUnclippedBoundsInRoot().top
        show(long)
        val factMoved = abs((fact.getUnclippedBoundsInRoot().top - place).value)
        assertTrue(factMoved < 1.5f, "$factMoved dp")

        // What the user opens grows down.
        val row = rule.onNodeWithText("Skill 12")
        val rowTop = row.getUnclippedBoundsInRoot().top
        row.performClick()
        assertTrue(fact.getUnclippedBoundsInRoot().top > place)
        assertTrue(abs((row.getUnclippedBoundsInRoot().top - rowTop).value) < 1.5f)

        // A list that the user sees from its start changes under its title.
        show(long.copy(status = MatchStatus.PROCESSING))
        val title = rule.onNodeWithText("Навыки").performScrollTo()
        val top = title.getUnclippedBoundsInRoot().top
        show(long)
        val titleMoved = abs((title.getUnclippedBoundsInRoot().top - top).value)
        assertTrue(titleMoved < 1.5f, "$titleMoved dp")
        title.assertIsDisplayed()
    }

    /** AC-45. */
    @Test
    fun aResultThatCameBehindTheTextDoesNotMoveThePlace() {
        val long = done.copy(requirements = rows + (1..12).map { must(MatchAnswer.HAVE, "Skill $it", "skill") })
        show(done)
        rule.onNodeWithText("Kotlin").performScrollTo().performClick()
        val fact = rule.onNodeWithText("Прочитанный текст").performScrollTo()
        val before = fact.getUnclippedBoundsInRoot().top
        fact.performClick()
        none("Навыки")
        show(long)
        rule.onNodeWithContentDescription("Назад").performClick()
        val moved = abs((fact.getUnclippedBoundsInRoot().top - before).value)
        assertTrue(moved < 1.5f, "$moved dp")
        // What was open is still open.
        row("Kotlin").assert(isFolded(false))
    }

    @Test
    fun theWordsAreInEnglishToo() {
        show(AnalysisState(vacancy(done), loadedMatch = done), "en")
        text("Required: 2 covered, 1 partly, 2 missing")
        text("Nice to have: 1 of 2")
        row("GitLab CI").assert(hasText("Partly"))
    }

    private fun must(answer: MatchAnswer, quote: String, cvQuote: String? = null, phrase: String? = null) =
        Requirement(Importance.MUST, answer, quote, cvQuote, phrase)

    private fun vacancy(match: CvMatch?) =
        Vacancy(
            id = "v1",
            status = VacancyStatus.DONE,
            title = "Android Developer",
            verdict = Verdict.FIT,
            stopFactors = emptyList(),
            questions = emptyList(),
            facts = Facts(workMode = ChoiceFact(WorkMode.REMOTE, "Fully remote")),
            text = "Fully remote",
            cvMatch = match,
        )

    /** As it is after an answer of the server. */
    private fun show(match: CvMatch?) = show(AnalysisState(vacancy(match?.withoutCvQuotes()), loadedMatch = match))

    private var isShown = false

    private fun show(newState: AnalysisState, language: String = "ru") {
        state = newState
        if (!isShown) {
            isShown = true
            rule.setContent {
                InLanguage(language) {
                    AnalysisContent(
                        state = state,
                        onIntent = { intents += it },
                        onBack = {},
                        onSignIn = {},
                        onCriteria = {},
                        onCv = { cvOpened++ },
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    /** A row is one phrase for TalkBack. */
    private fun row(quote: String): SemanticsNodeInteraction = rule.onNodeWithText(quote)

    private fun isFolded(folded: Boolean) =
        SemanticsMatcher.expectValue(
            SemanticsProperties.StateDescription,
            if (folded) "Свёрнуто" else "Развёрнуто",
        )

    private fun text(text: String, substring: Boolean = false): SemanticsNodeInteraction =
        rule.onNodeWithText(text, substring = substring).performScrollTo().assertIsDisplayed()

    private fun none(text: String, substring: Boolean = false) =
        rule.onAllNodesWithText(text, substring = substring).assertCountEquals(0)
}

package com.jobhunter2.evals

import com.jobhunter2.analysis.ChoiceFact
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.LanguageLevel
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.PageProblem
import com.jobhunter2.extraction.LlmRecord
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class MeasureLinksTest {
    private val facts =
        Facts(
            workMode = ChoiceFact(WorkMode.HYBRID, "2 days in the office"),
            polish = ChoiceFact(LanguageLevel.C1_PLUS, "fluent Polish"),
        )
    private val set =
        TaskSet(
            tasks = listOf("01", "02", "03").map { Task(it, "clean text", ExpectedKind.VACANCY, facts) },
            criteria = Criteria(setOf(WorkMode.REMOTE), emptySet(), LanguageSkill.UP_TO_B1, LanguageSkill.C1_PLUS),
        )
    private val pages =
        mapOf(
            "01" to page("Menu\n2 days in  the office\nfluent Polish"),
            "02" to page("Menu\nfluent Polish"),
            "03" to SavedPage("jobs.example.com", PageProblem.BLOCKED, null, 0, 80),
        )

    @Test
    fun onlyReadPagesAreMeasured() {
        assertEquals(listOf("01", "02"), set.withTextsOf(pages).tasks.map { it.id })
        assertEquals(listOf(Field.WORK_MODE), missingQuotes(facts, pages.getValue("02").text!!))
        val report = pagesReport(set, pages)
        assertContains(report, "цитат найдено 2 из 2")
        assertContains(report, "нет: work_mode «2 days in the office»")
        assertContains(report, "blocked")
        assertContains(report, "Прочитано 2 из 3, сайтов: 1")
    }

    @Test
    fun mistakesOfThePageAreShownApart() {
        val wrongMode = facts.copy(workMode = ChoiceFact(WorkMode.REMOTE, "another vacancy is remote"))
        val wrongBoth = wrongMode.copy(polish = ChoiceFact(LanguageLevel.B2, "good Polish"))
        val report =
            linksReport(
                "model-1",
                set.withTextsOf(pages),
                results = listOf(result("01", facts), result("02", wrongBoth)),
                clean = listOf(result("01", facts), result("02", facts.copy(polish = wrongBoth.polish))),
            )
        assertContains(report, "Отличия от эталона: 2")
        assertContains(
            report,
            "work_mode: нужно hybrid, ответ remote, ТОЛЬКО НА СТРАНИЦЕ, цитата «another vacancy is remote»",
        )
        assertContains(report, "polish: нужно c1_plus, ответ b2, есть и на чистом тексте")
        assertFalse("ВНИМАНИЕ" in report)
    }

    /** Otherwise a mistake of the new prompt looks like a mistake of the page. */
    @Test
    fun anotherPromptOfTheCleanRunIsShown() {
        val page = result("01", facts)
        val clean = page.copy(record = page.record.copy(promptVersion = "facts-0"))

        val report = linksReport("model-1", set.withTextsOf(pages), listOf(page), listOf(clean))

        assertContains(report, "ВНИМАНИЕ: чистый текст измерен с другим промптом: facts-1, facts-0")
    }

    private fun page(text: String) = SavedPage("jobs.example.com", null, text, 1_000, 100)

    private fun result(id: String, facts: Facts) =
        RunResult(id, ExpectedKind.VACANCY, facts, null, LlmRecord("model-1", "facts-1", 1, 5_000, 700, 0.013, 3_000))
}

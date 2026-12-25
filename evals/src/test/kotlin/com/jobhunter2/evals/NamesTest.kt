package com.jobhunter2.evals

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.extraction.LlmRecord
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class NamesTest {
    private val criteria = Criteria(emptySet(), emptySet(), LanguageSkill.C1_PLUS, LanguageSkill.C1_PLUS)

    @Test
    fun `names are compared without case and punctuation`() {
        val cases =
            mapOf(
                ("Fernlake Sp. z o.o." to "FERNLAKE sp. z o. o.") to NameResult.RIGHT,
                (null to null) to NameResult.RIGHT,
                (null to "") to NameResult.RIGHT,
                ("Android Developer (Remote)" to "Android Developer") to NameResult.PART,
                ("Fernlake" to "Fernlake Studio") to NameResult.PART,
                ("Fernlake" to null) to NameResult.EMPTY,
                ("Fernlake" to "Other Studio") to NameResult.WRONG,
                (null to "Fernlake") to NameResult.WRONG,
            )
        for ((names, expected) in cases) assertEquals(expected, compareName(names.first, names.second), "$names")
    }

    @Test
    fun `the report counts names and shows every one that is not right`() {
        val names = listOf("Fernlake", "Fernlake", null, "Fernlake").map { VacancyName("Developer", it) }
        val tasks = names.mapIndexed { i, name -> Task("0$i", "text", ExpectedKind.VACANCY, Facts(), name) }
        val results =
            listOf(
                result("00", VacancyName("Developer", "Fernlake")),
                result("01", VacancyName("Developer", null)),
                result("02", VacancyName("Senior Developer", "Job Site")),
                // A failure is counted in another line of the report.
                RunResult("03", null, null, FailureReason.TIMEOUT, record),
            )

        val text = namesReport(TaskSet(tasks, criteria), results)

        assertContains(text, "название: верно 2, частично 1, пусто 0, НЕВЕРНО 0")
        assertContains(text, "компания: верно 1, частично 0, пусто 1, НЕВЕРНО 1")
        assertContains(text, "02: нужно «», ответ «Job Site»")
        assertEquals("", namesReport(TaskSet(tasks.map { it.copy(name = null) }, criteria), results))
    }

    private val record = LlmRecord("model-1", "facts-1", 1, 5_000, 700, 0.013, 3_000)

    private fun result(id: String, name: VacancyName) = RunResult(id, ExpectedKind.VACANCY, Facts(), null, record, name)
}

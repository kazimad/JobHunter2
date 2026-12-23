package com.jobhunter2.evals

import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.WorkMode
import kotlin.test.Test
import kotlin.test.assertEquals

class ComparisonTest {
    private val criteria =
        Criteria(setOf(WorkMode.REMOTE), setOf(ContractType.B2B), LanguageSkill.UP_TO_B1, LanguageSkill.B2)

    private fun label(workMode: String, extra: String = "", tail: String = ""): Label =
        json.decodeFromString(
            """{"fields": {"work_mode": {"value": "$workMode", "quote": "q"}$extra}$tail}""",
        )

    @Test
    fun `rules are compared with the owner's verdict`() {
        val labels =
            mapOf(
                "same fit" to label("remote", tail = """, "verdict": "fit""""),
                "same stop" to label("office", tail = """, "verdict": "stop""""),
                "rules too strict" to label("office", tail = """, "verdict": "fit""""),
                "rules miss a reason" to label("remote", tail = """, "verdict": "stop""""),
                "unsure" to label("remote", tail = """, "verdict": "unsure""""),
            )
        assertEquals(
            mapOf(
                "same fit" to true,
                "same stop" to true,
                "rules too strict" to false,
                "rules miss a reason" to false,
                "unsure" to null,
            ),
            checkRules(labels, criteria).associate { it.id to it.agrees },
        )
    }

    @Test
    fun `only answers are compared, not quotes`() {
        val hours = """, "workload": {"value": "part_time", "quote": "a", "hours_min": 20}"""
        val sameHours = """, "workload": {"value": "part_time", "quote": "b", "hours_min": 20.0, "hours_max": null}"""
        val otherHours = """, "workload": {"value": "part_time", "quote": "a", "hours_min": 28}"""
        val drafts = mapOf("1" to label("remote", hours), "2" to label("remote", hours), "3" to label("remote"))
        val labels =
            mapOf("1" to label("remote", sameHours), "2" to label("hybrid", otherHours), "3" to label("remote"))
        assertEquals(
            listOf(Difference("2", Field.WORK_MODE), Difference("2", Field.WORKLOAD)),
            compareAnswers(labels, drafts),
        )
    }

    @Test
    fun `the order of contract types does not matter`() {
        fun contract(types: String) =
            mapOf(
                "1" to label("remote", """, "contract": {"value": [$types], "quote": "q"}"""),
            )
        val both = contract(""""b2b", "employment"""")
        assertEquals(emptyList(), compareAnswers(both, contract(""""employment", "b2b"""")))
        assertEquals(listOf(Difference("1", Field.CONTRACT)), compareAnswers(both, contract(""""b2b"""")))
    }

    @Test
    fun `an unfinished label can be read`() {
        val label =
            json.decodeFromString<Label>(
                """{"fields": {"work_mode": {"value": null, "quote": ""}}}""",
            )
        assertEquals(false, label.checked)
        assertEquals(null, label.verdict)
    }
}

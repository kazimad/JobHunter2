package com.jobhunter2.analysis

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextChecksTest {
    private val text = "We offer a B2B\n  contract.\n\nWork is fully\u00A0remote."

    @Test
    fun ac11_textLengthIsLimited() {
        assertEquals(TextError.TOO_SHORT, checkVacancyText("a".repeat(150)))
        assertEquals(TextError.TOO_SHORT, checkVacancyText("a".repeat(150) + " ".repeat(500)))
        assertNull(checkVacancyText("a".repeat(200)))
        assertNull(checkVacancyText("a".repeat(20_000)))
        assertEquals(TextError.TOO_LONG, checkVacancyText("a".repeat(20_001)))
    }

    @Test
    fun ac16_onlySpacesMayDiffer() {
        assertFalse(isUnverified("B2B contract"))
        assertFalse(isUnverified("fully remote"))
        assertTrue(isUnverified("b2b contract"))
        assertTrue(isUnverified("B2B agreement"))
        assertTrue(isUnverified("  "))
    }

    @Test
    fun ac27_polishLettersAreEqualToPlainOnes() {
        val typo = "Zespoł spotyka się w Łodzi"

        fun isRejected(quote: String): Boolean {
            val facts = Facts(region = ChoiceFact(Region.POLAND, quote))
            return verifyQuotes(facts, typo).region.unverified
        }

        assertFalse(isRejected("Zespół spotyka się w Łodzi"))
        assertFalse(isRejected("Zespol spotyka sie w Lodzi"))
        assertTrue(isRejected("Zespół spotka się w Łodzi"))
        assertTrue(isRejected("zespół spotyka się"))
    }

    @Test
    fun ac06_everyFieldIsChecked() {
        val quote = "not in the text"
        val facts =
            Facts(
                workMode = ChoiceFact(WorkMode.REMOTE, quote),
                region = ChoiceFact(Region.POLAND, quote),
                contract = ContractFact(setOf(ContractType.B2B), quote),
                polish = ChoiceFact(LanguageLevel.B2, quote),
                english = ChoiceFact(LanguageLevel.B2, quote),
                workload = WorkloadFact(Workload.FULL_TIME, quote = quote),
                rate = RateFact(RateAnswer.STATED, quote = quote),
                exclusivity = ChoiceFact(Exclusivity.ALLOWED, quote),
            )
        val checked = verifyQuotes(facts, text)
        assertEquals(Field.entries.toList(), Field.entries.filter { checked[it].unverified })
    }

    @Test
    fun missingFactNeedsNoQuote() = assertEquals(Facts(), verifyQuotes(Facts(), text))

    @Test
    fun labelFromTheFormIsReadAsFacts() {
        val json = """
            {"work_mode": {"value": "remote", "quote": "fully remote"}, "contract": {"value": ["b2b"], "quote": "B2B contract"},
             "workload": {"value": "part_time", "quote": "20 h", "hours_min": 20, "hours_max": 20}}
        """
        val expected =
            Facts(
                workMode = ChoiceFact(WorkMode.REMOTE, "fully remote"),
                contract = ContractFact(setOf(ContractType.B2B), "B2B contract"),
                workload = WorkloadFact(Workload.PART_TIME, 20.0, 20.0, "20 h"),
            )
        assertEquals(expected, Json.decodeFromString<Facts>(json))
    }

    private fun isUnverified(quote: String): Boolean =
        verifyQuotes(Facts(contract = ContractFact(setOf(ContractType.B2B), quote)), text).contract.unverified
}

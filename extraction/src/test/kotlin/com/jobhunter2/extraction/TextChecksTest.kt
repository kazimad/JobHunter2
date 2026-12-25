package com.jobhunter2.extraction

import com.jobhunter2.analysis.ChoiceFact
import com.jobhunter2.analysis.ContractFact
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Exclusivity
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.LanguageLevel
import com.jobhunter2.analysis.RateAnswer
import com.jobhunter2.analysis.RateFact
import com.jobhunter2.analysis.Region
import com.jobhunter2.analysis.TextError
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.analysis.Workload
import com.jobhunter2.analysis.WorkloadFact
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

    /** Spec 002, FR-2. */
    @Test
    fun linksDoNotMakeAShortTextLonger() {
        val link = "HTTPS://example.com/" + "a".repeat(200)
        assertEquals(TextError.TOO_SHORT, checkVacancyText("Android Developer $link"))
        assertNull(checkVacancyText("a".repeat(200) + " " + link))
        assertEquals(TextError.TOO_LONG, checkVacancyText("a".repeat(19_900) + " " + link))
    }

    @Test
    fun firstLinkIsFound() {
        assertEquals("https://a.example/1?x=2#y", firstLink("Look (https://a.example/1?x=2#y), or http://b.example"))
        assertEquals("http://a.example/", firstLink("„http://a.example/”."))
        assertNull(firstLink("example.com is not a full link"))
    }

    @Test
    fun ac16_onlySpacesMayDiffer() {
        assertFalse(isUnverified("B2B contract"))
        assertFalse(isUnverified("fully remote"))
        assertTrue(isUnverified("b2b contract"))
        assertTrue(isUnverified("B2B agreement"))
        assertTrue(isUnverified("  "))
    }

    /** Thin, narrow non-breaking and figure spaces: seen in amounts on real sites. */
    @Test
    fun ac16_everyKindOfSpaceIsEqual() {
        for (space in listOf("\u2009", "\u202F", "\u2007", "\u3000")) {
            val page = "Rate: 160$space–${space}180 PLN/h"
            val facts = Facts(rate = RateFact(RateAnswer.STATED, quote = "160 – 180 PLN/h"))
            assertFalse(verifyQuotes(facts, page).rate.unverified)
        }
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

    private fun isUnverified(quote: String): Boolean =
        verifyQuotes(Facts(contract = ContractFact(setOf(ContractType.B2B), quote)), text).contract.unverified
}

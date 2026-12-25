package com.jobhunter2.extraction

import com.jobhunter2.analysis.Fact
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.TextError
import com.jobhunter2.analysis.VACANCY_TEXT_LENGTH
import com.jobhunter2.api.PageProblem

private val LINK = Regex("https?://\\S+", RegexOption.IGNORE_CASE)

/**
 * Checks the length before any LLM call (FR-1). Returns null when the text is fine.
 * Links do not make a short text longer, but they count for the upper limit: the LLM reads them too (spec 002, FR-2).
 */
fun checkVacancyText(text: String): TextError? =
    when {
        text.trim().length > VACANCY_TEXT_LENGTH.last -> TextError.TOO_LONG
        text.replace(LINK, "").trim().length < VACANCY_TEXT_LENGTH.first -> TextError.TOO_SHORT
        else -> null
    }

/** The same check for a text that came from a page (spec 002, FR-12). */
fun checkPageText(text: String): PageProblem? =
    when (checkVacancyText(text)) {
        TextError.TOO_SHORT -> PageProblem.NO_TEXT
        TextError.TOO_LONG -> PageProblem.TOO_LARGE
        null -> null
    }

/** The link that the text came with, without the punctuation after it. */
fun firstLink(text: String): String? = LINK.find(text)?.value?.trimEnd { it in ".,;:!?)]}>\"'»”" }

/** Marks every stated fact whose quote is not in [text] word for word (FR-3, FR-4). */
fun verifyQuotes(facts: Facts, text: String): Facts {
    val source = text.comparable()

    fun isMissing(fact: Fact): Boolean =
        fact.isStated && !(fact.quote.isNotBlank() && fact.quote.comparable() in source)

    return with(facts) {
        copy(
            workMode = workMode.copy(unverified = isMissing(workMode)),
            region = region.copy(unverified = isMissing(region)),
            contract = contract.copy(unverified = isMissing(contract)),
            polish = polish.copy(unverified = isMissing(polish)),
            english = english.copy(unverified = isMissing(english)),
            workload = workload.copy(unverified = isMissing(workload)),
            rate = rate.copy(unverified = isMissing(rate)),
            exclusivity = exclusivity.copy(unverified = isMissing(exclusivity)),
        )
    }
}

/** Longer than any title or company. The user sees it in one line of a list. */
private const val MAX_NAME_LENGTH = 200

/** The title or the company, when it is in [text] by the same rules as a quote (spec 003, FR-1). Otherwise null. */
internal fun verifyName(name: String, text: String): String? =
    name
        .replace(SPACES, " ")
        .trim()
        .takeIf { it.isNotEmpty() && it.length <= MAX_NAME_LENGTH && it.comparable() in text.comparable() }

/** Every space of Unicode: sites put a thin or a non-breaking one into amounts, and an LLM quotes a plain one. */
private val SPACES = Regex("[\\s\\p{Z}]+")

/**
 * All kinds of spaces and line breaks are equal: a page and a copied text often differ in them.
 * Polish letters are equal to plain ones: LLMs silently correct a typo such as "Zespoł" when they quote.
 */
private fun String.comparable(): String =
    split(SPACES)
        .filter { it.isNotEmpty() }
        .joinToString(" ")
        .map { PLAIN_LETTERS[it] ?: it }
        .joinToString("")

private val PLAIN_LETTERS = "ąćęłńóśźżĄĆĘŁŃÓŚŹŻ".zip("acelnoszzACELNOSZZ").toMap()

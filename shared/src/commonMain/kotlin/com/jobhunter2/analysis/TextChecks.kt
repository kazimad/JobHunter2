package com.jobhunter2.analysis

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class TextError {
    @SerialName("text_too_short")
    TOO_SHORT,

    @SerialName("text_too_long")
    TOO_LONG,
}

private val TEXT_LENGTH = 200..20_000

/** Checks the length before any LLM call (FR-1). Returns null when the text is fine. */
fun checkVacancyText(text: String): TextError? {
    val length = text.trim().length
    return when {
        length < TEXT_LENGTH.first -> TextError.TOO_SHORT
        length > TEXT_LENGTH.last -> TextError.TOO_LONG
        else -> null
    }
}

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

/**
 * Spaces, line breaks and non-breaking spaces are equal: a page and a copied text often differ in them.
 * Polish letters are equal to plain ones: LLMs silently correct a typo such as "Zespoł" when they quote.
 */
private fun String.comparable(): String =
    split(Regex("[\\s\\u00A0]+"))
        .filter { it.isNotEmpty() }
        .joinToString(" ")
        .map { PLAIN_LETTERS[it] ?: it }
        .joinToString("")

private val PLAIN_LETTERS = "ąćęłńóśźżĄĆĘŁŃÓŚŹŻ".zip("acelnoszzACELNOSZZ").toMap()

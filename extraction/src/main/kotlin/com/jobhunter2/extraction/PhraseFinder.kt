package com.jobhunter2.extraction

import com.jobhunter2.analysis.Requirement

/** Longer than almost every sentence. A page that lost its line breaks can be one line of 20,000 characters. */
private const val MAX_PHRASE_LENGTH = 300

/**
 * Finds the words around the quotes from one vacancy (spec 006, FR-31). A quote is often one word, and nobody can say what
 * "integration" means without its sentence.
 */
internal class PhraseFinder(
    text: String,
) {
    private class Phrase(
        val text: String,
    ) {
        val quotes = QuoteFinder(text)
    }

    private val phrases =
        text
            .lines()
            // Before the split: it is slow on a long row of spaces.
            .flatMap { it.oneLine().split(SENTENCE_END) }
            .map { line -> line.trimStart { !it.isLetterOrDigit() && it !in "(\"«„“.#" } }
            .filter { it.isNotEmpty() }
            .distinct()
            .map(::Phrase)

    /** The same [requirements] with their phrases. A phrase that adds nothing to the quote is left out. */
    fun addTo(requirements: List<Requirement>): List<Requirement> {
        val quotes = requirements.map { it.vacancyQuote }
        return requirements.map { it.copy(vacancyPhrase = phrase(it.vacancyQuote, quotes)) }
    }

    /** The same word can be in the title and in a story about the company. The requirements stand together, so the others show the place. */
    private fun phrase(quote: String, all: List<String>): String? {
        val best = phrases.filter { quote in it.quotes }.maxByOrNull { phrase -> all.count { it in phrase.quotes } }
        return best?.let { cut(it, quote) }?.takeIf { it.letters() != quote.letters() }
    }

    /** The places of a quote are good for the phrase itself: both have the same length, letter by letter. */
    private fun cut(phrase: Phrase, quote: String): String {
        val text = phrase.text
        if (text.length <= MAX_PHRASE_LENGTH) return text
        val place = phrase.quotes.places(quote).first()
        val spare = (MAX_PHRASE_LENGTH - place.count() - 2 * DOTS.length).coerceAtLeast(0)
        val start = (place.first - spare / 2).coerceIn(0, text.length - place.count() - spare)
        val end = start + place.count() + spare
        // Only whole words, but never less than the quote.
        val space = text.indexOf(' ', start)
        val from =
            when {
                start == 0 -> 0
                space in start until place.first -> space + 1
                else -> place.first
            }
        val to = if (end == text.length) end else text.lastIndexOf(' ', end).coerceAtLeast(place.last + 1)
        return (if (from > 0) DOTS else "") + text.substring(from, to) + (if (to < text.length) DOTS else "")
    }

    private fun String.letters() = comparable().filter { it.isLetterOrDigit() }.lowercase()
}

private const val DOTS = "…"

/** A new sentence starts with a capital letter, a number or a sign of a list. After "e.g." the sentence goes on. */
private val SENTENCE_END =
    Regex(
        "(?<=[.!?;])(?<!\\b(?:e\\.g|i\\.e|m\\.in|np|min|max|tj|tzn|incl|ca|ok|vs|approx)\\.)\\s+(?=[\\p{Lu}\\d\\p{P}\\p{S}])|\\s+(?=[•·▪●✅])",
    )

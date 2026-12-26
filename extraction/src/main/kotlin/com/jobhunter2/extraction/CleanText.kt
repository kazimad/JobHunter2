package com.jobhunter2.extraction

import com.jobhunter2.api.ContactKind

/** The text without contacts, and what was in it. */
data class CleanText(
    val text: String,
    val removed: List<ContactKind>,
)

/**
 * Removes phones, emails, links and the street address (spec 004, FR-13). Cities, years and large numbers stay (FR-14).
 * It is a guess by the look of the text, so the app asks the user to check the result (FR-15).
 */
fun removeContacts(text: String): CleanText {
    val removed = mutableSetOf<ContactKind>()
    val clean = CONTACTS.fold(text) { rest, (kind, pattern) -> rest.without(kind, pattern) { removed += kind } }
    return CleanText(clean, removed.sorted())
}

/** Spaces before a contact go away with it. Inside a pattern they would take a minute for a text of 20,000 spaces. */
private fun String.without(kind: ContactKind, pattern: Regex, onRemoved: () -> Unit): String {
    val rest = StringBuilder()
    var end = 0
    for (match in pattern.findAll(this)) {
        if (kind == ContactKind.PHONE && isAmount(match, this)) continue
        rest.append(this, end, match.range.first)
        rest.setLength(rest.indexOfLast { it !in " \t\u00A0" } + 1)
        end = match.range.last + 1
        onRemoved()
    }
    return rest.append(this, end, length).toString()
}

/** 150 000 000, or 120 500 000 with a word after it. A number with a country code is never an amount. */
private fun isAmount(match: MatchResult, text: String): Boolean {
    if ('+' in match.value) return false
    val digits = match.value.filter(Char::isDigit)
    val after = text.substring(match.range.last + 1).take(4)
    return digits.endsWith("000000") || digits.endsWith("000") && WORD_AFTER.containsMatchIn(after)
}

private val WORD_AFTER = Regex("^\\s?\\+?\\s?\\p{L}")

private const val LINK = "(?i:https?://|www\\.)[^\\s|<>\"()\\[\\]]*[^\\s|<>\"()\\[\\].,;:!?]"

/** Only with a path: a bare domain can be the name of a company. */
private const val LINK_WITHOUT_SCHEME =
    "(?<![\\p{L}\\d_.@/-])(?:[\\p{L}\\d-]{1,63}\\.){1,4}" +
        "(?:com|org|net|io|dev|me|pl|eu|app|co|ua|uk|de|ly|page|site|info|to|gg|ai|xyz|tech|online|pro|in)" +
        "/[^\\s|<>\"()\\[\\]]*[^\\s|<>\"()\\[\\].,;:!?]"

private const val EMAIL =
    "(?<![\\p{L}\\d._%+-])[\\p{L}\\d._%+-]{1,64}+@(?:[\\p{L}\\d-]{1,63}\\.){1,5}\\p{L}{2,24}"

private const val HOUSE =
    "\\d{1,4}[A-Za-z]?(?:\\s?/\\s?\\d{1,4}[A-Za-z]?)?(?!\\d)" +
        "(?:,?\\s?(?:m|lok|apt|кв)\\.?\\s?\\d{1,4})?"

/** ul. Długa 5/12, вул. Хрещатик, буд. 1, ulica 3 Maja 5. The short "os." after a number means "people". */
private const val STREET_BEFORE_NUMBER =
    "(?<![\\p{L}\\d_.-])(?<!\\d\\s)" +
        "(?:(?:[Uu]l|[Aa]l|[Pp]l|[Oo]s|[Вв]ул|[Уу]л|[Пп]росп|[Бб]ул|[Пп]ер)\\.\\s?" +
        "|(?:[Uu]lica|[Aa]leja|[Aa]leje|[Oo]siedle|[Уу]лица|[Вв]улиця|[Пп]роспект)\\s)" +
        "(?=(?:\\d{1,2}\\s)?(?:\\p{L}{1,4}\\.\\s?)?\\p{Lu})[^\\n,;|]{2,40}?" +
        ",?\\s(?:(?:д|дом|буд|nr)\\.?\\s?)?$HOUSE"

/** Hauptstraße 5 */
private const val GERMAN_STREET = "(?<!\\p{L})\\p{Lu}\\p{L}{1,40}(?:straße|strasse|str\\.)\\s$HOUSE"

/** 221B Baker Street */
private const val NUMBER_BEFORE_STREET =
    "(?<![\\p{L}\\d_.,-])\\d{1,4}[A-Za-z]?\\s(?:\\p{Lu}[\\p{L}.'’-]{0,30}\\s){1,3}" +
        "(?:Street|St|Avenue|Ave|Road|Rd|Lane|Boulevard|Blvd)\\b\\.?"

/** A Polish code looks like "10-100 people", so it counts only between a comma and a city or another comma. */
private const val POSTAL_CODE =
    "(?m)(?:^|(?<=[,;|•]))[ \\t]*(?:PL-)?\\d{2}-\\d{3}(?=\\s\\p{Lu}\\p{Ll}|[ \\t]*(?:[,;|]|$))"

private const val GAP = "[ \\u00A0./-]"

/** With a country code any grouping is a phone. Without it only the usual ones: dates and versions look different. */
private const val PHONE =
    "(?:(?<![\\p{L}\\d+])\\+\\(?\\d(?:[ \\u00A0.()/-]{0,3}\\d){6,14}" +
        "|(?<![\\p{L}\\d+,.:/-])(?:0048$GAP?|[018]$GAP?(?=\\(|\\d{3}$GAP)|\\(0\\)$GAP?)?(?:" +
        "\\(?\\d{3}\\)?$GAP{0,2}\\d{3}$GAP\\d{3,4}" +
        "|\\(?\\d{2,3}\\)?$GAP{1,2}\\d{3}$GAP\\d{2}$GAP\\d{2}" +
        "|\\(?\\d{2}\\)?$GAP{1,2}\\d{3}$GAP?\\d{4}" +
        "|\\d{3}$GAP\\d{2}$GAP\\d{2}$GAP\\d{2}" +
        "|0\\d(?:$GAP\\d{2}){4}" +
        "|\\d{9,12}))(?![\\d%])"

/** The order matters: a link may hold an email or digits, and a postal code looks like a part of a phone. */
private val CONTACTS: List<Pair<ContactKind, Regex>> =
    listOf(
        ContactKind.LINK to LINK,
        ContactKind.LINK to LINK_WITHOUT_SCHEME,
        ContactKind.EMAIL to EMAIL,
        ContactKind.ADDRESS to STREET_BEFORE_NUMBER,
        ContactKind.ADDRESS to GERMAN_STREET,
        ContactKind.ADDRESS to NUMBER_BEFORE_STREET,
        ContactKind.ADDRESS to POSTAL_CODE,
        ContactKind.PHONE to PHONE,
    ).map { (kind, pattern) -> kind to Regex(pattern) }

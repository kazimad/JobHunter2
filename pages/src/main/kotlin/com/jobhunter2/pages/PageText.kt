package com.jobhunter2.pages

import com.jobhunter2.analysis.VACANCY_TEXT_LENGTH
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeVisitor

/**
 * Everything that the page says about its vacancy (spec 002, FR-9, FR-10, FR-13): the visible text
 * and those lines of the `JobPosting` markup that the visible text does not have.
 */
internal fun htmlToText(html: ByteArray, charset: String?, url: String): String {
    val document = Jsoup.parse(html.inputStream(), charset, url)
    // The markup is in a script, so it is read first.
    val markup = document.jobPosting()?.toLines().orEmpty()

    document.select(NOT_CONTENT).remove()
    // A footer inside of the vacancy can hold its conditions.
    document.select("footer").filter { it.closest("main, article") == null }.forEach { it.remove() }
    document.select("[style]").filter { HIDDEN_STYLE.containsMatchIn(it.attr("style")) }.forEach { it.remove() }
    document.removeSimilarVacancies()
    val withCards = document.body().toPlainText()
    document.removeCards()
    val withoutCards = document.body().toPlainText()

    // Nothing but cards: a list of vacancies. The LLM has to see it to answer `not_a_vacancy`.
    val isList = markup.isEmpty() && withoutCards.length < VACANCY_TEXT_LENGTH.first
    val visible = if (isList) withCards else withoutCards

    val text = StringBuilder(visible)
    val known = visible.comparable()
    for (line in markup.distinct()) {
        // Too long to be analysed already. Without this a huge page would take minutes.
        if (text.length > VACANCY_TEXT_LENGTH.last) break
        if (line.comparable().let { it.isNotEmpty() && it !in known }) text.append('\n').append(line)
    }
    return text.trim().toString()
}

/** Not a part of the text, or a part of the site and not of the vacancy. */
private const val NOT_CONTENT =
    "script, style, noscript, template, svg, iframe, head, [hidden], nav, [role=navigation], dialog, [role=dialog]"

private val HIDDEN_STYLE = Regex("""display\s*:\s*none|visibility\s*:\s*hidden""", RegexOption.IGNORE_CASE)

// region Other vacancies

/**
 * The whole title of a block, such as "Similar offers", "08 Podobne oferty" or "More jobs at Example".
 * It is strict on purpose: "Other roles and responsibilities" is a part of a vacancy.
 */
private val SIMILAR =
    Regex(
        listOf(
            """[\d\W]*""",
            """((see|check|view|browse|explore|zobacz|sprawdź|przeglądaj)\s+)?""",
            """((also|all|our|też|także|nasze)\s+)*""",
            """(similar|related|recommended|suggested|other|more|podobne|polecane|inne|pozostałe|więcej)\s+""",
            """(\p{L}+\s+)?""",
            """(jobs|offers|vacancies|positions|openings|roles|oferty|ofert|ogłoszenia|ogłoszeń|stanowiska)""",
            """(\s+(pracy|at|from|in|by|for|w|od|z|dla|tej|tego|pracodawcy|firmy)\b.{0,40})?\W*""",
        ).joinToString(""),
        RegexOption.IGNORE_CASE,
    )
private const val MAX_TITLE = 60

/** A page of a stranger can have thousands of such titles, and each one costs a walk up the page. */
private const val MAX_BLOCKS = 50

private fun Document.removeSimilarVacancies() {
    val titles = select(TITLES).filter { it.text().isSimilarTitle() }
    val labels = body().allTextNodes().filter { it.text().isSimilarTitle() }.mapNotNull { it.parent() }
    for (title in (titles + labels).take(MAX_BLOCKS)) {
        // It can be gone together with an earlier block.
        if (title.ownerDocument() == null || title.closest("body") == null) continue
        val block = title.blockWithThisTitle()
        if (block.text().length <= title.text().length) block.nextUntilTitle(title).forEach { it.remove() }
        block.remove()
    }
}

private fun String.isSimilarTitle(): Boolean = length <= MAX_TITLE && SIMILAR.matches(trim())

/** The largest element that begins with this title and has no other part of the page. */
private fun Element.blockWithThisTitle(): Element {
    val title = text()
    var block = this
    while (true) {
        val parent = block.parent() ?: return block
        val isTooWide = parent.normalName() == "body" || parent.selectFirst("main, [role=main]") != null
        if (isTooWide || parent.hasNextPart(this) || !parent.text().startsWith(title)) return block
        block = parent
    }
}

private fun Element.nextUntilTitle(title: Element): List<Element> =
    generateSequence(nextElementSibling()) { it.nextElementSibling() }.takeWhile { !it.hasNextPart(title) }.toList()

/**
 * A title of the same level or a higher one begins another part of the page, for example the vacancy itself.
 * A title with a link names another vacancy, so it stays in the part of [title].
 */
private fun Element.hasNextPart(title: Element): Boolean =
    select(TITLES).any {
        it.level <= title.level &&
            it !== title &&
            it.closest("a[href]") == null &&
            it.selectFirst("a[href]") == null &&
            it !in title.parents() &&
            title !in it.parents()
    }

private const val TITLES = "h1, h2, h3, h4, h5, h6"

/** Text without a title tag can only be told from the main titles. */
private val Element.level: Int get() = closest(TITLES)?.normalName()?.last()?.digitToInt() ?: 3

/** A link around whole blocks is a card that leads to another page. A link inside a sentence stays. */
private fun Document.removeCards() {
    select(
        "a[href]",
    ).filter { it.selectFirst("h1") == null && it.selectFirst(CARD_PARTS) != null }.forEach { it.remove() }
}

private const val CARD_PARTS = "div, p, h2, h3, h4, h5, h6, ul, ol, li, section, article, table"

// endregion

// region Text

/** These do not separate words: `<b>An</b>droid`. Other inline elements usually are labels side by side. */
private val INSIDE_WORDS =
    setOf("a", "b", "strong", "i", "em", "u", "s", "sup", "sub", "mark", "small", "code", "font", "wbr")

private fun Element.allTextNodes(): List<TextNode> =
    buildList {
        traverse { node, _ -> if (node is TextNode) add(node) }
    }

/** Lines of the page as a person sees them, without empty ones. */
private fun Element.toPlainText(): String {
    val text = StringBuilder()
    var isNewItem = false

    fun separate(node: Node) {
        if (node !is Element) return
        if (node.isBlock ||
            node.normalName() == "br"
        ) {
            text.append('\n')
        } else if (node.normalName() !in INSIDE_WORDS) {
            text.append(' ')
        }
    }

    traverse(
        object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                separate(node)
                if (node is Element && node.normalName() == "li") isNewItem = true
                if (node !is TextNode) return
                // The text of an item can be deeper: `<li><p>Kotlin</p></li>`.
                if (isNewItem && !node.isBlank) {
                    text.append("- ")
                    isNewItem = false
                }
                text.append(node.wholeText.replace(LINE_BREAKS, " "))
            }

            override fun tail(node: Node, depth: Int) = separate(node)
        },
    )
    return text
        .lines()
        .map { it.replace(SPACES, " ").trim() }
        .filter { line -> line.any { it.isLetterOrDigit() } }
        .joinToString("\n")
}

private val LINE_BREAKS = Regex("""[\r\n]+""")
private val SPACES = Regex("""[\s\u00A0]+""")

private fun String.comparable(): String = filter { it.isLetterOrDigit() }.lowercase()

// endregion

// region JobPosting markup, https://schema.org/JobPosting

private val json = Json { isLenient = true }

/** What can hold a fact. The description is HTML, the others are short. */
private val MARKUP_FIELDS =
    listOf(
        "jobLocationType",
        "applicantLocationRequirements",
        "jobLocation",
        "employmentType",
        "workHours",
        "baseSalary",
        "qualifications",
        "skills",
        "responsibilities",
    )

private fun Document.jobPosting(): JsonObject? {
    val postings =
        select("script[type=application/ld+json]").flatMap { script ->
            val root = runCatching { json.parseToJsonElement(script.data()) }.getOrNull()
            root?.candidates().orEmpty().filter { "JobPosting" in it["@type"].words() }
        }
    // Several ones are a list of vacancies. Only the one with the title of the page is ours.
    return postings.singleOrNull()
        ?: selectFirst("h1")?.let { title -> postings.singleOrNull { it["title"].words() == title.text() } }
}

private fun JsonElement.candidates(): List<JsonObject> =
    when (this) {
        is JsonArray -> filterIsInstance<JsonObject>()
        is JsonObject -> listOf(this) + (this["@graph"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        else -> emptyList()
    }

private fun JsonObject.toLines(): List<String> {
    val fields = MARKUP_FIELDS.mapNotNull { name -> this[name].words().ifEmpty { null }?.let { "$name: $it" } }
    return listOf(this["title"].words()) + this["description"].words().htmlToLines() +
        fields.flatMap { it.htmlToLines() }
}

/** All values inside, without service ones such as `@type`. The depth has a limit: a stranger wrote it. */
private fun JsonElement?.words(depth: Int = 10): String =
    when (this) {
        null -> ""
        is JsonPrimitive -> contentOrNull.orEmpty()
        is JsonArray -> if (depth == 0) "" else joinToString(", ") { it.words(depth - 1) }
        is JsonObject ->
            if (depth == 0) {
                ""
            } else {
                val values = filterKeys { !it.startsWith('@') }.values.map { it.words(depth - 1) }
                values.filter { it.isNotEmpty() }.joinToString(" ")
            }
    }

private fun String.htmlToLines(): List<String> {
    val body = Jsoup.parseBodyFragment(this).body()
    // Some sites escape the tags twice.
    val once = if (ESCAPED_TAG.containsMatchIn(body.text())) Jsoup.parseBodyFragment(body.text()).body() else body
    return once.toPlainText().lines()
}

private val ESCAPED_TAG = Regex("</?(p|div|br|ul|li|strong|h\\d)\\b", RegexOption.IGNORE_CASE)

// endregion

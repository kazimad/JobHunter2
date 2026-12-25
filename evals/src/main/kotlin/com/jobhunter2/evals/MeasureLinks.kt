package com.jobhunter2.evals

import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.wireName
import com.jobhunter2.api.PageProblem
import com.jobhunter2.extraction.checkPageText
import com.jobhunter2.extraction.verifyQuotes
import com.jobhunter2.pages.PageLoader
import com.jobhunter2.pages.linkKey
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.system.exitProcess

private const val LINKS_BUDGET_USD = 0.5

private val LINKS_USAGE =
    """
    ./gradlew :evals:links --args="load"     загрузить страницы и найти в них проверенные цитаты, бесплатно
    ./gradlew :evals:links --args="$DRY_RUN"  проверка самого скрипта, без LLM
    ./gradlew :evals:links --args="sonnet"   разобрать загруженные страницы, стоит денег
    ./gradlew :evals:links --args="private/runs/имя-links.json"  отчёт заново по сохранённым ответам, без LLM
    """.trimIndent()

/** What the server would get from one link. It holds the text of a real vacancy, so it is private. */
@Serializable
data class SavedPage(
    val site: String?,
    val problem: PageProblem?,
    val text: String?,
    val sizeBytes: Long,
    val durationMs: Long,
)

/**
 * Section 8 of spec 002: the same vacancies as in the reference set, but read from their pages.
 * The right answers are the facts that the owner has checked.
 */
fun main(args: Array<String>) {
    val private = File("private")
    val reference = readReferenceSet(private)
    val folder = File(private, "pages")
    val command = args.singleOrNull() ?: fail(LINKS_USAGE)
    if (command == "load") {
        val links = json.decodeFromString<Map<String, String>>(File(private, "links.json").readText())
        println(pagesReport(reference, runBlocking { loadPages(links, folder) }))
    } else if (command.endsWith(".json")) {
        reportLinksAgain(File(command), reference.withTextsOf(readPages(folder)))
    } else {
        val candidate =
            if (command == DRY_RUN) dryRun(emptyMap()) else candidate(command) ?: fail(LINKS_USAGE)
        val pages = readPages(folder).ifEmpty { fail("Сначала загрузи страницы.\n\n$LINKS_USAGE") }
        val set = reference.withTextsOf(pages)
        val results = runBlocking { measure(candidate, set.tasks, Budget(LINKS_BUDGET_USD)) }
        if (results.isNotEmpty()) {
            val runs = File(private, "runs")
            val text = linksReport(candidate.model, set, results, clean = lastRun(runs, candidate.model))
            println("\n$text")
            if (command == DRY_RUN) exitProcess(0)
            val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"))
            File(runs, "$time-${candidate.model}-links.json").writeText(prettyJson.encodeToString(results))
            File(runs, "$time-${candidate.model}-links.txt").writeText(text)
        }
    }
    // HTTP clients keep background threads alive.
    exitProcess(0)
}

/** After a change of the reference set or of the quote check there is no need to pay for the same answers again. */
private fun reportLinksAgain(file: File, set: TaskSet) {
    val results = json.decodeFromString<List<RunResult>>(file.readText()).withQuotesCheckedAgain(set)
    val model = results.first().record.model
    val text = linksReport(model, set, results, clean = lastRun(file.absoluteFile.parentFile, model))
    println("\n$text")
    File(file.path.removeSuffix(".json") + ".txt").writeText(text)
}

/** Every page is loaded once in its life, one after another: these are sites of other people. */
private suspend fun loadPages(links: Map<String, String>, folder: File): Map<String, SavedPage> {
    folder.mkdirs()
    PageLoader().use { loader ->
        for ((id, link) in links) {
            val file = File(folder, "$id.json")
            if (file.exists()) continue
            // Without advertising marks: they are not needed here.
            val page = loader.load(linkKey(link) ?: link)
            val problem = page.problem ?: checkPageText(page.text.orEmpty())
            val saved = SavedPage(page.site, problem, page.text, page.sizeBytes, page.durationMs)
            file.writeText(prettyJson.encodeToString(saved))
        }
    }
    return readPages(folder)
}

private fun readPages(folder: File): Map<String, SavedPage> =
    folder
        .listFiles { file -> file.extension == "json" }
        .orEmpty()
        .sortedBy { it.name }
        .associate { it.nameWithoutExtension to json.decodeFromString(it.readText()) }

/** Only the vacancies whose page was read. */
fun TaskSet.withTextsOf(pages: Map<String, SavedPage>): TaskSet =
    copy(
        tasks =
            tasks.mapNotNull { task ->
                val page = pages[task.id]?.takeIf { it.problem == null }
                page?.text?.let { task.copy(text = it) }
            },
    )

/** Without the LLM: facts whose checked quote is not in the text of the page. */
fun missingQuotes(facts: Facts, pageText: String): List<Field> =
    verifyQuotes(facts, pageText).let { checked -> Field.entries.filter { checked[it].unverified } }

fun pagesReport(reference: TaskSet, pages: Map<String, SavedPage>): String =
    buildString {
        val facts = reference.tasks.associate { it.id to it.facts }
        for ((id, page) in pages) {
            append("$id %-28s %5d мс  ".format(page.site, page.durationMs))
            val known = facts[id]
            if (page.problem != null || known == null) {
                appendLine(page.problem?.wireName ?: "нет в эталоне")
                continue
            }
            val text = page.text.orEmpty()
            val missing = missingQuotes(known, text)
            val stated = Field.entries.count { known[it].isStated }
            appendLine("%5d символов, цитат найдено %d из %d".format(text.length, stated - missing.size, stated))
            missing.forEach { appendLine("     нет: ${it.wireName} «${known[it].quote}»") }
        }
        val read = pages.values.filter { it.problem == null }
        append("Прочитано ${read.size} из ${pages.size}, сайтов: ${read.map { it.site }.distinct().size}")
    }

/** [clean] is the run on the texts without menus and other vacancies. It shows which mistakes come from the page. */
fun linksReport(model: String, set: TaskSet, results: List<RunResult>, clean: List<RunResult>): String =
    buildString {
        val score = Score(set, results)
        val cleanMistakes = Score(set, clean).mistakes.toSet()
        val versions = (results + clean).map { it.record.promptVersion }.distinct()
        appendLine("=== $model, страницы по ссылкам: ${results.size} из ${set.tasks.size} ===")
        // Then the prompt can cause the difference too, not only the page.
        if (versions.size > 1) {
            appendLine("ВНИМАНИЕ: чистый текст измерен с другим промптом: ${versions.joinToString()}")
        }
        appendLine("Пропущенные стоп-факторы: ${score.missedStops.withCount()}")
        appendLine("Ложные стопы: ${score.falseStops.withCount()}")
        appendLine("Путаница fit и clarify: ${score.otherVerdicts.withCount()}")
        appendLine("Неверный тип текста или сбой: ${score.wrongKind.map { it.id }.withCount()}")
        appendLine("Отличия от эталона: ${score.mistakes.size}")
        for (mistake in score.mistakes) {
            val (id, field) = mistake
            val expected = set.tasks.first { it.id == id }.facts
            val actual = checkNotNull(results.first { it.id == id }.facts)
            val origin = if (mistake in cleanMistakes) "есть и на чистом тексте" else "ТОЛЬКО НА СТРАНИЦЕ"
            val answers = "нужно ${expected.show(field)}, ответ ${actual.show(field)}"
            appendLine("    $id ${field.wireName}: $answers, $origin, цитата «${actual[field].quote}»")
        }
        append(namesReport(set, results))
        append(operations(results))
    }

/** Empty when this model was not measured. */
private fun lastRun(folder: File, model: String): List<RunResult> {
    val files = folder.listFiles { file -> file.name.endsWith("-$model.json") }.orEmpty()
    val last = files.maxByOrNull { it.name } ?: return emptyList()
    return json.decodeFromString(last.readText())
}

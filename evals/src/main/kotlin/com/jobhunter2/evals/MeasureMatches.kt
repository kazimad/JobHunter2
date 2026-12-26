package com.jobhunter2.evals

import com.jobhunter2.analysis.Requirement
import com.jobhunter2.extraction.ClaudeClient
import com.jobhunter2.extraction.ClaudeModel
import com.jobhunter2.extraction.CvMatcher
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.Matching
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.system.exitProcess

/** Spec 006, section 8. */
private const val BUDGET_USD = 5.0

private val USAGE =
    """
    Что измерить?
      ./gradlew :evals:matches --args="$DRY_RUN"            проверка самого скрипта, без LLM
      ./gradlew :evals:matches --args="sonnet invented"    придуманное CV и придуманные вакансии, стоит денег
      ./gradlew :evals:matches --args="sonnet private"     твоё CV из private/cv.txt и 10 настоящих вакансий, стоит денег
      ./gradlew :evals:matches --args="private/runs/имя.json"  отчёт заново по сохранённым ответам, без LLM
    """.trimIndent()

/** Compares vacancies with a CV and prints a report (T35). Results go to `private/runs/`. */
fun main(args: Array<String>) {
    val private = File("private")
    val command = args.toList()
    when {
        command == listOf(DRY_RUN) -> {
            val set = readMatchSet(MatchSet.INVENTED, private)
            println(matchReport(DRY_RUN, set, set.tasks.map { it.rightAnswer() }))
        }

        command.size == 1 && command.single().endsWith(".json") -> {
            val file = File(command.single())
            val results = json.decodeFromString<List<MatchResult>>(file.readText())
            val set = readMatchSet(file.nameWithoutExtension.substringAfterLast('-'), private)
            save(file.path.removeSuffix(".json"), results.first().record.model, set, results)
        }

        command.size == 2 -> {
            val (name, setName) = command
            val model = ClaudeModel.entries.find { it.name.equals(name, ignoreCase = true) } ?: fail(USAGE)
            val set = readMatchSet(setName, private)
            println("${model.id}: ${set.tasks.size} вакансий, набор ${set.name}")
            val results = runBlocking { measureMatches(model, set) }
            if (results.isNotEmpty()) {
                val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"))
                val path = File(private, "runs").apply { mkdirs() }.path + "/$time-${model.id}-match-${set.name}"
                // First of all: the answers cost money.
                File("$path.json").writeText(prettyJson.encodeToString(results))
                save(path, model.id, set, results)
            }
        }

        else -> fail(USAGE)
    }
    // HTTP clients keep background threads alive.
    exitProcess(0)
}

private fun readMatchSet(name: String, private: File): MatchSet =
    when (name) {
        MatchSet.INVENTED -> MatchSet.readInvented(File("cv-match"))
        MatchSet.PRIVATE -> MatchSet.readPrivate(private)
        else -> fail("Не знаю набор «$name».\n\n$USAGE")
    }

private suspend fun measureMatches(model: ClaudeModel, set: MatchSet): List<MatchResult> {
    val matcher = CvMatcher(ClaudeClient.fromEnv(model), { set.today })
    return runWithin(Budget(BUDGET_USD), set.tasks, parallel = 4, ::println) { task ->
        matcher.match(task.text, set.cv).toResult(task.id)
    }
}

private fun save(path: String, model: String, set: MatchSet, results: List<MatchResult>) {
    val text = matchReport(model, set, results)
    println("\n$text")
    File("$path.txt").writeText(text)
    if (set.name != MatchSet.PRIVATE) return
    File("$path-review.html").writeText(reviewPage(File("cv-match/review.html").readText(), set, results))
    println("Страница для проверки: evals/$path-review.html")
}

/** What a perfect model would return. */
internal fun MatchTask.rightAnswer(): MatchResult {
    val rows = checkNotNull(expected).requirements.map { Requirement(it.importance, it.answer, it.quote, it.cvQuote) }
    val record =
        LlmRecord(DRY_RUN, DRY_RUN, calls = 1, inputTokens = 0, outputTokens = 0, costUsd = 0.0, durationMs = 0)
    return Matching.Done(rows, record).toResult(id)
}

@Serializable
private data class ReviewCard(
    val id: String,
    val text: String,
    val rows: List<Requirement>,
)

/** A page for the owner of the CV: only this person knows which answers are right. Works without a server. */
internal fun reviewPage(template: String, set: MatchSet, results: List<MatchResult>): String {
    val textById = set.tasks.associate { it.id to it.text }
    val cards =
        results.mapNotNull { result ->
            result.requirements?.let { ReviewCard(result.id, textById.getValue(result.id), it) }
        }
    // The texts of strangers must not close the script.
    return template.replace("\"CARDS\"", prettyJson.encodeToString(cards).replace("<", "\\u003c"))
}

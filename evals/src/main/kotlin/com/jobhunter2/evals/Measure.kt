package com.jobhunter2.evals

import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.verifyQuotes
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.DoubleAdder
import kotlin.system.exitProcess

private const val BUDGET_USD = 5.0

private val USAGE =
    """
    Какую модель измерить? Можно назвать несколько.
      ./gradlew :evals:measure --args="haiku sonnet opus"   Claude, стоит денег. Нужен доступ к Claude API
      ./gradlew :evals:measure --args="gpt-oss:20b"         любая модель из Ollama, бесплатно
      ./gradlew :evals:measure --args="$DRY_RUN"             проверка самого скрипта, без LLM
      ./gradlew :evals:measure --args="private/runs/имя.json"  отчёт заново по сохранённым ответам, без LLM
    """.trimIndent()

/**
 * Runs models over the real and the invented texts and prints a report for each (T10).
 * Results go to `private/runs/`: they hold quotes from real vacancies.
 */
fun main(args: Array<String>) {
    val private = File("private")
    if (args.isNotEmpty() && args.all { it.endsWith(".json") }) {
        args.forEach { reportAgain(File(it), private) }
        return
    }
    val candidates =
        args.map { name ->
            val found = if (name == DRY_RUN) dryRun(readAnswers(private, "second")) else candidate(name)
            found ?: fail("Не знаю модель «$name».\n\n$USAGE")
        }
    if (candidates.isEmpty()) fail(USAGE)

    val reference = readReferenceSet(private)
    val synthetic = SyntheticSet.read(File("synthetic")).toTaskSet()
    val budget = Budget(BUDGET_USD)

    val runs = File(private, "runs").apply { mkdirs() }
    candidates.forEach { candidate ->
        println("\n${candidate.model}: ${reference.tasks.size + synthetic.tasks.size} текстов")
        val results = runBlocking { measure(candidate, reference.tasks + synthetic.tasks, budget) }
        if (results.isEmpty()) return@forEach

        val text = report(candidate.model, reference, synthetic, results)
        println("\n$text")
        if (candidate.model == DRY_RUN) return@forEach
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"))
        val name = "$time-${candidate.model.replace(Regex("[^A-Za-z0-9.-]"), "-")}"
        File(runs, "$name.json").writeText(prettyJson.encodeToString(results))
        File(runs, "$name.txt").writeText(text)
        println("Сохранено: evals/private/runs/$name")
    }
    // HTTP clients keep background threads alive.
    exitProcess(0)
}

/** After a change of the reference set or of the metrics there is no need to pay for the same answers again. */
private fun reportAgain(file: File, private: File) {
    val reference = readReferenceSet(private)
    val synthetic = SyntheticSet.read(File("synthetic")).toTaskSet()
    val all = reference.copy(tasks = reference.tasks + synthetic.tasks)
    val results = json.decodeFromString<List<RunResult>>(file.readText()).withQuotesCheckedAgain(all)
    val text = report(results.first().record.model, reference, synthetic, results)
    println("\n$text")
    File(file.path.removeSuffix(".json") + ".txt").writeText(text)
}

/** The quotes are checked by code, not by the LLM, so the current check applies to old answers too. */
internal fun List<RunResult>.withQuotesCheckedAgain(set: TaskSet): List<RunResult> {
    val textById = set.tasks.associate { it.id to it.text }
    return map { result ->
        result.copy(facts = result.facts?.let { verifyQuotes(it, textById.getValue(result.id)) })
    }
}

/** Money for one launch, shared by all models. */
class Budget(
    val limitUsd: Double,
) {
    private val spent = DoubleAdder()
    val isSpent: Boolean get() = spent.sum() >= limitUsd

    fun add(usd: Double) = spent.add(usd)
}

/** Returns fewer results than [tasks] when the money is over, and none when the model cannot be reached at all. */
suspend fun measure(
    candidate: Candidate,
    tasks: List<Task>,
    budget: Budget,
    log: (String) -> Unit = ::println,
): List<RunResult> = runWithin(budget, tasks, candidate.parallel, log) { candidate.extract(it).toResult(it.id) }

/** One answer of a model with its price. */
interface Measured {
    val id: String
    val failure: FailureReason?
    val record: LlmRecord
}

/** The common part of all measurements: see [measure]. */
internal suspend fun <T, R : Measured> runWithin(
    budget: Budget,
    tasks: List<T>,
    parallel: Int,
    log: (String) -> Unit,
    ask: suspend (T) -> R,
): List<R> {
    suspend fun run(task: T): R? {
        if (budget.isSpent) return null
        val result = ask(task)
        budget.add(result.record.costUsd)
        val outcome = result.failure?.let { "сбой ${it.name}" } ?: "готово"
        log("  ${result.id}: $outcome, %.1f с, ${usd(result.record.costUsd)}".format(result.record.durationMs / 1000.0))
        return result
    }

    // One text first: a wrong key or a stopped Ollama must not fail 47 times.
    val first = tasks.firstOrNull()?.let { run(it) } ?: return emptyList()
    when (first.failure) {
        FailureReason.REJECTED_REQUEST -> {
            log("Запрос не принят. Проверь доступ, баланс и имя модели.")
            return emptyList()
        }

        FailureReason.UNAVAILABLE -> {
            log("Модель недоступна. Проверь сеть. Для локальной модели: запущена ли Ollama.")
            return emptyList()
        }

        else -> {}
    }

    val permits = Semaphore(parallel)
    val rest =
        coroutineScope {
            tasks.drop(1).map { task -> async { permits.withPermit { run(task) } } }.awaitAll()
        }
    val results = listOf(first) + rest.filterNotNull()
    if (results.size < tasks.size) log("Остановлено: потрачен лимит ${usd(budget.limitUsd)}")
    return results
}

internal val prettyJson = Json { prettyPrint = true }

internal fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}

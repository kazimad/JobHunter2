package com.jobhunter2.evals

import com.jobhunter2.extraction.ClaudeClient
import com.jobhunter2.extraction.LlmClient
import com.jobhunter2.extraction.SERVER_MODEL
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.system.exitProcess

private const val BUDGET_USD = 1.0

/** Takes a worse result than before. The thresholds stay. */
private const val WORSE = "worse"

/**
 * Asks the model of the server about the invented texts and saves its answers for CI (ADR-030). It costs money, but only for the
 * answers that are not recorded yet.
 */
fun main(args: Array<String>) {
    val command = "./gradlew :evals:record"
    val worseCommand = "$command --args=\"$WORSE\""
    if (args.any { it != WORSE }) fail("Можно только: $command или $worseCommand")

    val refused = File("private/runs/refused-answers.json")
    val refusal =
        runBlocking {
            val sets = InventedSets(File("."))
            record(sets, RecordingFolder(File("recorded")), refused, WORSE in args) {
                ClaudeClient.fromEnv(SERVER_MODEL)
            }
        }
    if (refusal != null) {
        val hint = if (refusal.canAccept) " Согласен с этим: $worseCommand" else ""
        fail("Файлы в evals/recorded/ не изменены.$hint\nОтветы, за которые уже заплачено: evals/$refused")
    }
    // HTTP clients keep background threads alive.
    exitProcess(0)
}

/** Why nothing was saved. */
internal class Refusal(
    /** The thresholds are reached, but it was better before. */
    val canAccept: Boolean,
)

/**
 * Returns null when everything is saved. Otherwise the answers go to [refused]: they are paid for, and the next run takes them from
 * there.
 */
internal suspend fun record(
    sets: InventedSets,
    folder: RecordingFolder,
    refused: File,
    acceptWorse: Boolean,
    log: (String) -> Unit = ::println,
    llm: () -> LlmClient,
): Refusal? {
    val before = folder.quality()
    val recorder = Recorder(SERVER_MODEL, folder.answers() + readAnswers(refused), llm)
    val check = sets.check(Budget(BUDGET_USD), parallel = 4, log = log, client = recorder::client)

    log("\nОшибки: ${check.mistakes.size}")
    check.mistakes.forEach { log("  $it") }
    log("Качество: ${check.quality}")
    val worse = before?.let { check.quality.worseThan(it) }.orEmpty()
    (check.problems + worse).forEach { log("  $it") }

    if (check.problems.isNotEmpty() || (worse.isNotEmpty() && !acceptWorse)) {
        refused.absoluteFile.parentFile.mkdirs()
        writeAnswers(refused, recorder.answers)
        return Refusal(canAccept = check.problems.isEmpty())
    }
    folder.save(recorder.answers, check.quality)
    refused.delete()
    log("Сохранено: evals/recorded/, ответов ${recorder.answers.size}")
    return null
}

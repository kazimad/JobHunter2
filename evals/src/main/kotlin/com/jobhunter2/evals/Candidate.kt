package com.jobhunter2.evals

import com.jobhunter2.analysis.Facts
import com.jobhunter2.extraction.ClaudeClient
import com.jobhunter2.extraction.ClaudeModel
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.FactExtractor
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.verifyQuotes
import kotlin.time.Duration.Companion.minutes

/** A model to measure. */
class Candidate(
    val model: String,
    /** How many texts it gets at the same time. */
    val parallel: Int,
    val extract: suspend (Task) -> Extraction,
)

const val DRY_RUN = "dry-run"

/** A Claude model by its short name. Any other name with a colon is an Ollama model, such as `gpt-oss:20b`. */
fun candidate(name: String): Candidate? {
    val claude = ClaudeModel.entries.find { it.name.equals(name, ignoreCase = true) }
    return when {
        claude != null -> {
            val extractor = FactExtractor(ClaudeClient.fromEnv(claude))
            Candidate(claude.id, parallel = 4) { extractor.extract(it.text) }
        }

        ':' in name -> {
            // A local model is slower than the limit for users, and its speed is not what we measure.
            val extractor = FactExtractor(OllamaClient(name), timeLimit = 10.minutes)
            Candidate(name, parallel = 1) { extractor.extract(it.text) }
        }

        else -> null
    }
}

/** No LLM and no cost. Returns the facts of [answers], or the right answer, to check the script itself. */
fun dryRun(answers: Map<String, Facts>): Candidate =
    Candidate(DRY_RUN, parallel = 1) { task ->
        val record =
            LlmRecord(DRY_RUN, DRY_RUN, calls = 1, inputTokens = 0, outputTokens = 0, costUsd = 0.0, durationMs = 0)
        when (task.kind) {
            ExpectedKind.VACANCY -> {
                val facts = verifyQuotes(answers[task.id] ?: task.facts, task.text)
                Extraction.Done(facts, record, task.name?.title, task.name?.company)
            }

            ExpectedKind.NOT_A_VACANCY -> Extraction.NotAVacancy(record)
            ExpectedKind.OTHER_LANGUAGE -> Extraction.UnsupportedLanguage(record)
        }
    }

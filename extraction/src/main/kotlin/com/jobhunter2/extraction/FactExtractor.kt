package com.jobhunter2.extraction

import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Turns a vacancy text into facts with checked quotes (FR-1…FR-6, FR-15).
 * One analysis makes at most two LLM calls: the second one repairs a broken answer or bad quotes.
 */
class FactExtractor(
    private val llm: LlmClient,
    /** For the whole analysis, both calls together. */
    private val timeLimit: Duration = 60.seconds,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    suspend fun extract(text: String): Extraction {
        checkVacancyText(text)?.let { return Extraction.Rejected(it) }

        val session = Session(text)
        var attempt = session.ask()
        if (attempt == Attempt.Failed(FailureReason.BROKEN_ANSWER)) attempt = session.ask(SCHEMA_NOTE)

        return when (attempt) {
            is Attempt.Failed -> {
                Extraction.Failed(attempt.reason, session.record())
            }

            is Attempt.Parsed -> {
                when (attempt.answer.kind) {
                    TextKind.NOT_A_VACANCY -> Extraction.NotAVacancy(session.record())
                    TextKind.OTHER_LANGUAGE -> Extraction.UnsupportedLanguage(session.record())
                    TextKind.VACANCY -> session.check(attempt.answer)
                }
            }
        }
    }

    private suspend fun Session.check(answer: LlmAnswer): Extraction.Done {
        val facts = verifyQuotes(answer.facts, text)
        val badQuotes = Field.entries.filter { facts[it].unverified }.toSet()

        // A wrong name is not worth a second call: it does not change the verdict (ADR-014).
        fun done(facts: Facts) =
            Extraction.Done(facts, record(), verifyName(answer.title, text), verifyName(answer.company, text))

        if (badQuotes.isEmpty() || calls == MAX_CALLS) return done(facts)

        // The repair failed: the first answer is still complete, and its bad quotes stay marked.
        val second = (ask(quoteNote(badQuotes)) as? Attempt.Parsed)?.answer?.takeIf { it.kind == TextKind.VACANCY }
        val repaired = if (second == null) facts else facts.replace(badQuotes, verifyQuotes(second.facts, text))
        return done(repaired)
    }

    /** Counts calls, tokens and time of one analysis. */
    private inner class Session(
        val text: String,
    ) {
        var calls = 0
            private set
        private val started = timeSource.markNow()
        private var usage = TokenUsage.NONE
        private var lastError: FailureReason? = null

        suspend fun ask(note: String? = null): Attempt {
            calls++
            val reply =
                withTimeoutOrNull(timeLimit - started.elapsedNow()) { llm.ask(factsRequest(text, note)) }
                    ?: LlmReply.Failure(FailureReason.TIMEOUT)
            usage += reply.usage
            val attempt =
                when (reply) {
                    is LlmReply.Failure -> Attempt.Failed(reply.reason)
                    is LlmReply.Answer -> parseAnswer(reply.json)?.let(Attempt::Parsed) ?: BROKEN
                }
            lastError = (attempt as? Attempt.Failed)?.reason
            return attempt
        }

        fun record() =
            LlmRecord(
                model = llm.model,
                promptVersion = PROMPT_VERSION,
                calls = calls,
                inputTokens = usage.input,
                outputTokens = usage.output,
                costUsd = llm.price.costOf(usage),
                durationMs = started.elapsedNow().inWholeMilliseconds,
                error = lastError,
            )
    }

    private sealed interface Attempt {
        data class Parsed(
            val answer: LlmAnswer,
        ) : Attempt

        data class Failed(
            val reason: FailureReason,
        ) : Attempt
    }

    private companion object {
        const val MAX_CALLS = 2
        val BROKEN = Attempt.Failed(FailureReason.BROKEN_ANSWER)
    }
}

/** Takes only [fields] from [other]: confirmed facts must not change because of a repeat. */
private fun Facts.replace(fields: Set<Field>, other: Facts): Facts {
    fun <T> pick(field: Field, get: Facts.() -> T): T = if (field in fields) other.get() else get()

    return Facts(
        workMode = pick(Field.WORK_MODE) { workMode },
        region = pick(Field.REGION) { region },
        contract = pick(Field.CONTRACT) { contract },
        polish = pick(Field.POLISH) { polish },
        english = pick(Field.ENGLISH) { english },
        workload = pick(Field.WORKLOAD) { workload },
        rate = pick(Field.RATE) { rate },
        exclusivity = pick(Field.EXCLUSIVITY) { exclusivity },
    )
}

package com.jobhunter2.extraction

import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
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

        val session = LlmSession(llm, PROMPT_VERSION, timeLimit, timeSource)
        var attempt = session.askFacts(text)
        if (attempt == Attempt.BROKEN) attempt = session.askFacts(text, SCHEMA_NOTE)

        return when (attempt) {
            is Attempt.Failed -> {
                Extraction.Failed(attempt.reason, session.record())
            }

            is Attempt.Parsed -> {
                when (attempt.answer.kind) {
                    TextKind.NOT_A_VACANCY -> Extraction.NotAVacancy(session.record())
                    TextKind.OTHER_LANGUAGE -> Extraction.UnsupportedLanguage(session.record())
                    TextKind.VACANCY -> session.check(attempt.answer, text)
                }
            }
        }
    }

    private suspend fun LlmSession.check(answer: LlmAnswer, text: String): Extraction.Done {
        val facts = verifyQuotes(answer.facts, text)
        val badQuotes = Field.entries.filter { facts[it].unverified }.toSet()

        // A wrong name is not worth a second call: it does not change the verdict (ADR-014).
        fun done(facts: Facts) =
            Extraction.Done(facts, record(), verifyName(answer.title, text), verifyName(answer.company, text))

        if (badQuotes.isEmpty() || !canRepeat) return done(facts)

        // The repair failed: the first answer is still complete, and its bad quotes stay marked.
        val second = (askFacts(text, quoteNote(badQuotes)) as? Attempt.Parsed)?.answer
        if (second?.kind != TextKind.VACANCY) return done(facts)
        return done(facts.replace(badQuotes, verifyQuotes(second.facts, text)))
    }

    private suspend fun LlmSession.askFacts(text: String, note: String? = null): Attempt<LlmAnswer> =
        ask(factsRequest(text, note), ::parseAnswer)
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

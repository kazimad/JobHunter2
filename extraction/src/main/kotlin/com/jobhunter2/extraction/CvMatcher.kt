package com.jobhunter2.extraction

import com.jobhunter2.analysis.MAX_REQUIREMENTS
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.analysis.Requirement
import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** What [CvMatcher] returns. */
sealed interface Matching {
    val record: LlmRecord

    /** [requirements] are in the order of the screen (spec 006, FR-30). An empty list: the vacancy asks for nothing. */
    data class Done(
        val requirements: List<Requirement>,
        override val record: LlmRecord,
    ) : Matching

    data class Failed(
        val reason: FailureReason,
        override val record: LlmRecord,
    ) : Matching
}

/**
 * Finds the requirements of a vacancy and what the CV says about each of them (spec 006, FR-5…FR-16).
 * The LLM only points at words in both texts, and the code checks that the words are there.
 */
class CvMatcher(
    private val llm: LlmClient,
    /** The LLM does not know the date, and without it "2021 – now" has no length (FR-10). */
    private val today: () -> LocalDate = LocalDate::now,
    /** For both calls together. */
    private val timeLimit: Duration = 60.seconds,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    suspend fun match(vacancy: String, cv: String): Matching {
        val date = today()
        val session = LlmSession(llm, MATCH_PROMPT_VERSION, timeLimit, timeSource)
        var attempt = session.ask(matchRequest(vacancy, cv, date), ::parseRows)
        if (attempt == Attempt.BROKEN) {
            attempt = session.ask(matchRequest(vacancy, cv, date, MATCH_SCHEMA_NOTE), ::parseRows)
        }
        val first =
            when (attempt) {
                is Attempt.Failed -> return Matching.Failed(attempt.reason, session.record())
                is Attempt.Parsed -> attempt.answer
            }

        val check = RowCheck(vacancy, cv)
        val wrong =
            first.mapIndexedNotNull { index, row ->
                check.wrongQuotes(row).takeIf { it.isNotEmpty() }?.let { NumberedRow(index + 1, row, it) }
            }
        val rows =
            if (wrong.isEmpty() || !session.canRepeat) {
                first
            } else {
                // The repair failed: the first answer is still complete.
                val second = session.ask(repairRequest(vacancy, cv, date, wrong), ::parseRepairedRows)
                val repaired = (second as? Attempt.Parsed)?.answer.orEmpty()
                val right = first.filter(check::isRight).map { it.key }.toSet()
                first.mapIndexed { index, row -> check.repair(row, repaired[index + 1]?.takeIf { it.key !in right }) }
            }

        val requirements = PhraseFinder(vacancy).addTo(check.requirements(rows))
        // The vacancy has requirements, but nothing is left to show. An empty list would say that it has none (FR-8).
        if (requirements.isEmpty() && rows.isNotEmpty()) {
            val reason = FailureReason.BROKEN_ANSWER
            return Matching.Failed(reason, session.record().copy(error = reason))
        }
        return Matching.Done(requirements, session.record())
    }
}

/** Everything that code can check in the answer of the LLM. */
private class RowCheck(
    vacancy: String,
    cv: String,
) {
    private val vacancy = QuoteFinder(vacancy)
    private val cv = QuoteFinder(cv)

    fun wrongQuotes(row: LlmRow): List<String> =
        listOfNotNull(
            "vacancy_quote".takeIf { !row.isInVacancy() },
            "cv_quote".takeIf { !row.isProved() },
        )

    fun isRight(row: LlmRow): Boolean = wrongQuotes(row).isEmpty()

    /** Only what was wrong changes. An answer about another requirement must not get to this one (FR-13). */
    fun repair(row: LlmRow, second: LlmRow?): LlmRow =
        when {
            second == null || isRight(row) -> row
            !row.isInVacancy() -> second
            second.key == row.key -> row.copy(cvQuote = second.cvQuote, answer = second.answer)
            else -> row
        }

    /** Drops what cannot be shown, removes repeats, and keeps the required ones when there are too many (FR-7, FR-13). */
    fun requirements(rows: List<LlmRow>): List<Requirement> =
        rows
            .filter { it.isInVacancy() }
            .sortedWith(compareBy<LlmRow> { it.importance }.thenBy { vacancy.places(it.vacancyQuote).first().first })
            .distinctBy { it.key }
            .take(MAX_REQUIREMENTS)
            .map { it.toRequirement() }
            .sortedWith(compareBy<Requirement> { it.importance }.thenBy { it.answer })

    private fun LlmRow.toRequirement(): Requirement {
        val quote = vacancyQuote.oneLine()
        return when {
            !isProved() -> Requirement(importance, MatchAnswer.MISSING, quote, unverified = true)
            answer == MatchAnswer.MISSING -> Requirement(importance, answer, quote)
            else -> Requirement(importance, answer, quote, cvQuote.oneLine())
        }
    }

    private fun LlmRow.isInVacancy(): Boolean = vacancyQuote in vacancy

    private fun LlmRow.isProved(): Boolean = answer == MatchAnswer.MISSING || cvQuote in cv
}

/** Two rows with one key are the same requirement (FR-7). */
private val LlmRow.key: String get() = vacancyQuote.comparable().lowercase()

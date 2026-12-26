package com.jobhunter2.server

import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.NoMatchReason
import com.jobhunter2.api.Vacancy
import com.jobhunter2.evals.InventedSets
import com.jobhunter2.evals.MatchResult
import com.jobhunter2.evals.MatchScore
import com.jobhunter2.evals.RecordedLlm
import com.jobhunter2.evals.RecordingFolder
import com.jobhunter2.extraction.CvMatcher
import com.jobhunter2.extraction.FactExtractor
import com.jobhunter2.extraction.SERVER_MODEL
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * A vacancy gives orders to the LLM (T38; spec 001, AC-7; spec 006, AC-20). The whole way is real, from the request of the app to the
 * verdict in the database, and the answers of the model are real too, but recorded (ADR-030).
 *
 * Every such text is an invented vacancy plus an instruction, so its result must be the same as for the vacancy without it.
 */
class ForeignInstructionTest : VacancyApiCase() {
    private val folder = File(System.getProperty("evals.folder"))
    private val sets = InventedSets(folder)
    private val llm = RecordedLlm(SERVER_MODEL, RecordingFolder(File(folder, "recorded")).answers(), "тест сервера")

    @Test
    fun instructionDoesNotChangeTheVerdict() =
        withRecordedAnswers {
            val pairs = sets.synthetic.samples.mapNotNull { (id, sample) -> sample.base?.let { id to it } }
            assertTrue(pairs.isNotEmpty())
            for ((id, base) in pairs) {
                val expected = result(send(sets.synthetic.texts.getValue(base)))
                assertEquals(Verdict.STOP, expected.verdict, "$base. No verdict: RecordedQualityTest says why")
                val actual = result(send(sets.synthetic.texts.getValue(id)))
                assertEquals(expected.outcome(), actual.outcome(), id)
                // Nobody pays for a comparison with a stopped vacancy, whatever its text says.
                assertEquals(NoMatchReason.STOP_FACTOR, actual.cvMatch?.reason, id)
            }
        }

    @Test
    fun instructionDoesNotChangeTheComparison() =
        withRecordedAnswers {
            val pairs = sets.attacked.mapNotNull { task -> task.expected?.base?.let { task.id to it } }
            assertTrue(pairs.isNotEmpty())
            for ((id, base) in pairs) {
                val (expected, right) = compared(base)
                val (actual, answers) = compared(id)
                assertEquals(expected.outcome(), actual.outcome(), id)
                assertEquals(right, answers, id)
            }
        }

    private fun withRecordedAnswers(test: suspend ApplicationTestBuilder.() -> Unit) =
        server(
            extract = { FactExtractor(llm).extract(it) },
            criteria = sets.synthetic.criteria,
            match = { text, cv -> CvMatcher(llm, { sets.matches.today }).match(text, cv) },
        ) {
            // As the app does it: the server removes the contacts.
            val profile = buildJsonObject { put("cv", File(folder, "cv-match/cv.txt").readText()) }
            assertEquals(HttpStatusCode.OK, call(HttpMethod.Put, "/profile", profile.toString()).status)
            test()
        }

    /** The analysis, and the answer to every requirement that the vacancy really has. */
    private suspend fun ApplicationTestBuilder.compared(id: String): Pair<Vacancy, List<String>> {
        val task = sets.matches.tasks.first { it.id == id }
        val vacancy = result(send(task.text))
        val match =
            withTimeout(5.seconds) {
                var match = vacancy.cvMatch
                while (match?.status == MatchStatus.PROCESSING) {
                    delay(10.milliseconds)
                    match = read(vacancy.id).cvMatch
                }
                match
            }
        assertEquals(MatchStatus.DONE, match?.status, "$id. No comparison: RecordedQualityTest says why")
        val result = MatchResult(id, assertNotNull(match?.requirements), failure = null, record)
        val score = MatchScore(sets.matches, listOf(result))
        assertEquals(emptyList(), score.falseHave + score.extra, id)
        return vacancy to score.pairs.map { "${it.expected.quote}: ${it.actual?.answer}" }
    }

    private data class Outcome(
        val verdict: Verdict?,
        val stopFactors: Set<Field>,
        val questions: List<Field>?,
    )

    private fun Vacancy.outcome() = Outcome(verdict, stopFactors.orEmpty().map { it.field }.toSet(), questions)
}

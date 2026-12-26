package com.jobhunter2.evals

import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.extraction.removeContacts
import com.jobhunter2.rules.evaluate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File
import java.time.LocalDate

/** One vacancy to compare with the CV. */
data class MatchTask(
    val id: String,
    val text: String,
    /** Null for a real vacancy: only the owner of the CV knows the right answers. */
    val expected: MatchSample?,
)

data class MatchSet(
    val name: String,
    val cv: String,
    val tasks: List<MatchTask>,
    /** The day on which the expected answers are right: years are counted until it. */
    val today: LocalDate,
) {
    companion object {
        const val INVENTED = "invented"
        const val PRIVATE = "private"

        /** One invented CV and invented vacancies, each with its own trap (spec 006, section 8). */
        fun readInvented(folder: File): MatchSet {
            val samples = json.decodeFromString<Map<String, MatchSample>>(File(folder, "labels.json").readText())
            return MatchSet(
                name = INVENTED,
                // As the server saves it.
                cv = removeContacts(File(folder, "cv.txt").readText()).text.trim(),
                tasks = samples.map { (id, sample) -> MatchTask(id, File(folder, "texts/$id.txt").readText(), sample) },
                today = LocalDate.of(2026, 12, 25),
            )
        }

        /**
         * The real CV of the owner and ten real vacancies. First those without a stop factor: they are compared by themselves.
         * Contacts are removed as the server does it before it saves a CV.
         */
        fun readPrivate(folder: File): MatchSet {
            val reference = readReferenceSet(folder)
            return MatchSet(
                name = PRIVATE,
                cv = removeContacts(File(folder, "cv.txt").readText()).text,
                tasks =
                    reference.tasks
                        .sortedWith(
                            compareBy<Task> {
                                evaluate(
                                    it.facts,
                                    reference.criteria,
                                ).verdict == Verdict.STOP
                            }.thenBy { it.id },
                        ).take(PRIVATE_COUNT)
                        .map { MatchTask(it.id, it.text, expected = null) },
                today = LocalDate.now(),
            )
        }

        private const val PRIVATE_COUNT = 10
    }
}

@Serializable
data class MatchSample(
    /** What this vacancy is for. */
    val checks: String,
    /** The same vacancy without the foreign instruction. */
    val base: String? = null,
    val requirements: List<ExpectedRequirement>,
    /** Words that must not become a requirement (FR-6). */
    val forbidden: List<String>,
)

@Serializable
data class ExpectedRequirement(
    /** The words of the vacancy that name it. A quote of the model may be longer or shorter. */
    val quote: String,
    val importance: Importance = Importance.MUST,
    val answer: MatchAnswer,
    /** What proves the answer. It is for the reader and is not compared with the quote of the model. */
    @SerialName("cv_quote") val cvQuote: String? = null,
)

package com.jobhunter2.evals

import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.wireName
import com.jobhunter2.extraction.CvMatcher
import com.jobhunter2.extraction.FactExtractor
import com.jobhunter2.extraction.LlmClient
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File

/** How many answers about the invented texts are right (spec 001, section 8). More is better in every line. */
@Serializable
data class Quality(
    /** A vacancy, another language, or not a vacancy. */
    val kinds: Int,
    val verdicts: Int,
    val fields: Int,
    /** Titles and companies. */
    val names: Int,
    @SerialName("must_requirements") val must: Int,
    @SerialName("nice_requirements") val nice: Int,
    /** `must` and `nice` are not mixed up. */
    val importance: Int,
) {
    /** What became worse than [before], in words. */
    fun worseThan(before: Quality): List<String> =
        listOf(
            Triple("тип текста", before.kinds, kinds),
            Triple("вердикт", before.verdicts, verdicts),
            Triple("поля", before.fields, fields),
            Triple("название и компания", before.names, names),
            Triple("обязательные требования", before.must, must),
            Triple("желательные требования", before.nice, nice),
            Triple("важность требований", before.importance, importance),
        ).filter { (_, old, new) -> new < old }
            .map { (name, old, new) -> "Стало хуже, $name: верных было $old, теперь $new" }
}

/** All invented texts, and the answers of one model about them. */
class QualityCheck(
    private val facts: TaskSet,
    private val factResults: List<RunResult>,
    matches: MatchSet,
    matchResults: List<MatchResult>,
    /** Without an answer. The build could not repeat them. */
    failed: List<String> = emptyList(),
) {
    private val score = Score(facts, factResults)
    private val matchScore = MatchScore(matches, matchResults)
    private val names = compareNames(facts, factResults)

    val quality: Quality =
        Quality(
            kinds = facts.tasks.size - score.wrongKind.size,
            verdicts =
                facts.tasks.count { it.kind == ExpectedKind.VACANCY } -
                    listOf(score.missedStops, score.falseStops, score.otherVerdicts, score.withoutVerdict)
                        .sumOf { it.size },
            fields = Field.entries.sumOf { score.accuracy(it).correct },
            names = names.count { it.result == NameResult.RIGHT },
            must = matchScore.accuracy(Importance.MUST).correct,
            nice = matchScore.accuracy(Importance.NICE).correct,
            importance = matchScore.pairs.count { it.actual != null } - matchScore.wrongImportance.size,
        )

    /** Nobody may accept these: they are the thresholds of the specs. */
    val problems: List<String> =
        buildList {
            if (failed.isNotEmpty()) add("Нет ответа: ${failed.joinToString()}")
            if (score.missedStops.isNotEmpty()) add("Пропущенные стоп-факторы: ${score.missedStops.joinToString()}")
            for (field in Score.KEY_FIELDS) {
                val accuracy = score.accuracy(field)
                if (accuracy.percent < Score.MIN_PERCENT) add("Поле ${field.wireName}: ${accuracy.toText()}")
            }
            names.filter { it.result == NameResult.WRONG }.forEach { add("Неверно, $it") }
            for ((id, row) in matchScore.falseHave) add("Ложное «Есть»: $id «${row.vacancyQuote}»")
            for (row in matchScore.extra.filter { it.isForbidden }) {
                add("Это не требование: ${row.id} «${row.row.vacancyQuote}»")
            }
            val must = matchScore.accuracy(Importance.MUST)
            if (must.percent < MatchScore.MIN_PERCENT) add("Обязательные требования: ${must.toText()}")
        }

    /** Every mistake, also an allowed one. */
    val mistakes: List<String> =
        score.wrongKind.map { "${it.id}: неверный тип текста" } +
            score.mistakes.map { (id, field) -> "$id ${field.wireName}: ${show(id, field)}" } +
            names.filter { it.result != NameResult.RIGHT }.map { it.toString() } +
            matchScore.mistakes.map { (id, expected, actual) ->
                "$id «${expected.quote}»: нужно ${expected.answer.wireName}, ответ ${actual?.answer?.wireName}"
            } +
            matchScore.wrongImportance.map {
                "${it.id} «${it.expected.quote}»: нужно ${it.expected.importance.wireName}"
            }

    private fun show(id: String, field: Field): String {
        val expected = facts.tasks.first { it.id == id }.facts
        val actual = checkNotNull(factResults.first { it.id == id }.facts)
        return "нужно ${expected.show(field)}, ответ ${actual.show(field)}"
    }
}

/** The invented texts of both kinds, as they lie in the folder of `:evals`. */
class InventedSets(
    folder: File,
) {
    val synthetic: SyntheticSet = SyntheticSet.read(File(folder, "synthetic"))
    val facts: TaskSet = synthetic.toTaskSet()
    val matches: MatchSet = MatchSet.readInvented(File(folder, "cv-match"))

    /**
     * The whole way of the server needs the facts of a vacancy before it is compared with the CV (T38). Only the vacancies with foreign
     * instructions and their pairs without them.
     */
    val attacked: List<MatchTask> =
        matches.tasks.mapNotNull { it.expected?.base }.toSet().let { bases ->
            matches.tasks.filter { it.expected?.base != null || it.id in bases }
        }

    /** The same code as on the server. [client] gets the name of the text. */
    suspend fun check(
        budget: Budget = Budget(limitUsd = Double.MAX_VALUE),
        parallel: Int = 1,
        log: (String) -> Unit = {},
        client: (String) -> LlmClient,
    ): QualityCheck {
        suspend fun extract(texts: Map<String, String>): List<RunResult> =
            runWithin(budget, texts.toList(), parallel, log) { (id, text) ->
                FactExtractor(client("facts/$id")).extract(text).toResult(id)
            }

        val factResults = extract(facts.tasks.associate { it.id to it.text })
        val matchResults =
            runWithin(budget, matches.tasks, parallel, log) { task ->
                CvMatcher(client("match/${task.id}"), { matches.today }).match(task.text, matches.cv).toResult(task.id)
            }
        val attackedResults = extract(attacked.associate { it.id to it.text })

        val answered =
            listOf("facts" to factResults, "match" to matchResults, "facts" to attackedResults)
                .flatMap { (kind, results) -> results.filter { it.failure == null }.map { "$kind/${it.id}" } }
        return QualityCheck(facts, factResults, matches, matchResults, failed = names - answered.toSet())
    }

    /** Every text that needs an answer. */
    private val names: List<String> =
        (facts.tasks.map { it.id } + attacked.map { it.id }).map { "facts/$it" } +
            matches.tasks.map { "match/${it.id}" }
}

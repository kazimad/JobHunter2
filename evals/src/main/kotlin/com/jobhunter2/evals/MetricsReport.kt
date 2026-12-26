package com.jobhunter2.evals

import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.Metrics
import com.jobhunter2.api.WorkMetrics
import com.jobhunter2.extraction.PROMPT_VERSION
import com.jobhunter2.extraction.SERVER_MODEL
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The state of a limit. The worst one is the first, and the page shows them in this order. */
enum class LimitState {
    BROKEN,

    /** The number is good, but it says nothing about the prompt of today (spec 007, FR-13). */
    OLD_MEASUREMENT,
    NO_DATA,
    KEPT,
}

/** One promise of the specs and its number today (FR-10). */
data class Limit(
    val name: String,
    /** Null when there are no data. */
    val actual: String?,
    val allowed: String,
    val spec: String,
    val state: LimitState,
)

/** The last saved answers of the server's model about the real vacancies, counted with the rules of today (FR-8). */
class Measurement(
    val finishedAt: LocalDateTime,
    val model: String,
    val promptVersion: String,
    val score: Score,
    val vacancies: Int,
) {
    val isOld: Boolean = promptVersion != PROMPT_VERSION || !score.isComplete
}

/** The invented texts and the recorded answers about them (FR-9). [problems] break a threshold, a mistake can be allowed. */
class InventedQuality(
    val problems: List<String>,
    val mistakes: Int,
    /** The prompt has changed, and nobody has recorded new answers yet. */
    val isRecorded: Boolean = true,
)

class MetricsReport(
    val metrics: Metrics,
    /** Where [metrics] come from, in words. */
    val source: String,
    /** Null without the private folder or without a measurement in it. */
    val measurement: Measurement?,
    val invented: InventedQuality,
) {
    val limits: List<Limit> =
        (
            measuredLimits() + inventedLimit() +
                workLimits("Разбор", metrics.recent.facts, FACTS_LIMITS) +
                workLimits("Сравнение с CV", metrics.recent.cvMatch, CV_MATCH_LIMITS)
        ).sortedBy { it.state }

    val headline: String =
        limits.groupingBy { it.state }.eachCount().let { states ->
            val broken = states[LimitState.BROKEN] ?: 0
            val unknown = limits.size - broken - (states[LimitState.KEPT] ?: 0)
            listOfNotNull(
                if (broken > 0) "Нарушено: $broken" else null,
                if (broken == 0 && unknown > 0) "Нарушений нет" else null,
                if (unknown > 0) "не проверено: $unknown" else null,
            ).joinToString(", ").ifEmpty { "Все пределы соблюдены" }
        }

    /** Applied against the verdict `stop` (FR-6). */
    val appliedInSpiteOfStop: Int =
        metrics.statuses.filter { it.verdict == Verdict.STOP && it.status in AFTER_AN_APPLICATION }.sumOf { it.count }

    val skippedInSpiteOfFit: Int =
        metrics.statuses
            .filter { it.verdict == Verdict.FIT && it.status == ApplicationStatus.SKIPPED }
            .sumOf { it.count }

    private fun measuredLimits(): List<Limit> {
        fun limit(name: String, allowed: String, actual: (Score) -> Pair<String, Boolean>): Limit {
            val (value, isKept) = measurement?.let { actual(it.score) } ?: (null to true)
            val state =
                when {
                    value == null -> LimitState.NO_DATA
                    // Also in an old measurement: nobody has shown that it is better now.
                    !isKept -> LimitState.BROKEN
                    measurement!!.isOld -> LimitState.OLD_MEASUREMENT
                    else -> LimitState.KEPT
                }
            return Limit(name, value, allowed, "001, раздел 8", state)
        }
        return listOf(
            limit("Пропущенные стоп-факторы", "0") { "${it.missedStops.size}" to it.missedStops.isEmpty() },
        ) +
            Score.KEY_FIELDS.map { field ->
                limit("Верные ответы: ${field.title.lowercase()}", "не меньше ${Score.MIN_PERCENT.toInt()}%") {
                    it.accuracy(field).toText() to (it.accuracy(field).percent >= Score.MIN_PERCENT)
                }
            }
    }

    private fun inventedLimit(): Limit =
        Limit(
            "Придуманные тексты: нарушения порога",
            if (invented.isRecorded) "${invented.problems.size}" else "ответы не записаны",
            "0",
            "001 и 006, раздел 8",
            when {
                !invented.isRecorded -> LimitState.OLD_MEASUREMENT
                invented.problems.isNotEmpty() -> LimitState.BROKEN
                else -> LimitState.KEPT
            },
        )

    private fun workLimits(name: String, work: WorkMetrics?, limits: WorkLimits): List<Limit> {
        fun limit(what: String, actual: Double?, allowed: Double, show: (Double) -> String) =
            Limit(
                "$name: $what",
                actual?.let(show),
                "не больше ${show(allowed)}",
                "${limits.spec}, NFR",
                when {
                    actual == null -> LimitState.NO_DATA
                    actual > allowed -> LimitState.BROKEN
                    else -> LimitState.KEPT
                },
            )
        return listOf(
            limit("средняя цена", work?.averageUsd, limits.averageUsd, ::usd),
            limit("самый дорогой случай", work?.maxUsd, limits.maxUsd, ::usd),
            limit("время 95%", work?.slowMs?.let { it / 1000.0 }, limits.seconds, ::seconds),
        )
    }

    private class WorkLimits(
        val spec: String,
        val averageUsd: Double,
        val maxUsd: Double,
        val seconds: Double,
    )

    private companion object {
        val FACTS_LIMITS = WorkLimits("001", averageUsd = 0.02, maxUsd = 0.06, seconds = 30.0)
        val CV_MATCH_LIMITS = WorkLimits("006", MAX_AVERAGE_USD, MAX_ONE_USD, MAX_SECONDS.toDouble())
        val AFTER_AN_APPLICATION =
            setOf(
                ApplicationStatus.APPLIED,
                ApplicationStatus.INTERVIEW,
                ApplicationStatus.OFFER,
                ApplicationStatus.REJECTED,
            )
    }
}

private val RUN_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

/** Null when this computer has no measurement of [model]: only the owner has the real vacancies. */
fun readLastMeasurement(private: File, invented: TaskSet, model: String = SERVER_MODEL.id): Measurement? {
    // Other measurements have one more word at the end of the name.
    val name = Regex("(\\d{4}-\\d{2}-\\d{2}-\\d{6})-${Regex.escape(model)}\\.json")
    val (file, time) =
        File(private, "runs")
            .listFiles()
            .orEmpty()
            .mapNotNull { file -> name.matchEntire(file.name)?.let { file to it.groupValues[1] } }
            .maxByOrNull { (_, time) -> time } ?: return null
    val reference = readReferenceSet(private)
    val all = reference.copy(tasks = reference.tasks + invented.tasks)
    val results = json.decodeFromString<List<RunResult>>(file.readText()).withQuotesCheckedAgain(all)
    val record = results.first().record
    return Measurement(
        LocalDateTime.parse(time, RUN_TIME),
        record.model,
        record.promptVersion,
        Score(reference, results),
        reference.tasks.count { task -> results.any { it.id == task.id } },
    )
}

/** [folder] is the one of `:evals`. No calls of an LLM. */
suspend fun readInventedQuality(folder: File, sets: InventedSets = InventedSets(folder)): InventedQuality {
    val answers = RecordingFolder(File(folder, "recorded")).answers()
    return try {
        val check = sets.check { RecordedLlm(SERVER_MODEL, answers, it) }
        InventedQuality(check.problems, check.mistakes.size)
    } catch (_: NotRecorded) {
        InventedQuality(emptyList(), 0, isRecorded = false)
    }
}

internal val Field.title: String
    get() =
        when (this) {
            Field.WORK_MODE -> "Формат работы"
            Field.REGION -> "Регион"
            Field.CONTRACT -> "Контракт"
            Field.POLISH -> "Польский"
            Field.ENGLISH -> "Английский"
            Field.WORKLOAD -> "Занятость"
            Field.RATE -> "Ставка"
            Field.EXCLUSIVITY -> "Другая работа"
        }

internal fun seconds(value: Double): String = "%.1f с".format(Locale.ROOT, value)

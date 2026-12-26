package com.jobhunter2.api

import com.jobhunter2.analysis.Verdict
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/**
 * What the command `metrics` of the server prints for the report of the owner (spec 007). The app never sees it.
 * Only numbers, dates and codes: no texts, links, names, sites or accounts (FR-3).
 */
@Serializable
data class Metrics(
    @SerialName("counted_at") val countedAt: Instant,
    /** The last 28 days. */
    val recent: PeriodMetrics,
    /** The last 12 weeks of UTC, the oldest first. The last one is not over yet. */
    val weeks: List<PeriodMetrics>,
    /** The ready analyses of the last 28 days. */
    val statuses: List<StatusCount>,
)

/** Null instead of a work means that there was none, and it is not the same as zero (FR-12). */
@Serializable
data class PeriodMetrics(
    val from: Instant,
    val decisions: DecisionCount,
    val facts: WorkMetrics? = null,
    @SerialName("cv_match") val cvMatch: WorkMetrics? = null,
    val pages: WorkMetrics? = null,
)

/** How many of [vacancies] got a decision in 24 hours (spec 003, FR-30). All of them are older than that. */
@Serializable
data class DecisionCount(
    val vacancies: Int,
    val decided: Int,
)

@Serializable
data class WorkMetrics(
    val count: Int,
    /** Zero for pages: they cost nothing. */
    @SerialName("total_usd") val totalUsd: Double,
    @SerialName("average_usd") val averageUsd: Double,
    @SerialName("max_usd") val maxUsd: Double,
    /** Half of the work was not longer. */
    @SerialName("usual_ms") val usualMs: Long,
    /** 95% of the work was not longer. */
    @SerialName("slow_ms") val slowMs: Long,
    /** By the code of the error. */
    val failures: Map<String, Int> = emptyMap(),
)

@Serializable
data class StatusCount(
    /** Null while the person has no criteria. */
    val verdict: Verdict?,
    val status: ApplicationStatus,
    val count: Int,
)

@file:OptIn(ExperimentalSerializationApi::class)

package com.jobhunter2.api

import com.jobhunter2.analysis.Verdict
import kotlinx.datetime.LocalDate
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** What the user decided about a vacancy (spec 003, section 3). Any status can follow any other. */
@Serializable
enum class ApplicationStatus {
    @SerialName("deciding")
    DECIDING,

    @SerialName("applied")
    APPLIED,

    @SerialName("interview")
    INTERVIEW,

    @SerialName("offer")
    OFFER,

    /** By the company. */
    @SerialName("rejected")
    REJECTED,

    /** By the user, at any stage. */
    @SerialName("skipped")
    SKIPPED,

    ;

    /** There is nothing more to do, so there is no next step. */
    val isFinal: Boolean get() = this == REJECTED || this == SKIPPED
}

/** Every vacancy has exactly one, with the same `id`. */
@Serializable
data class Application(
    val status: ApplicationStatus,
    @SerialName("status_changed_at") val statusChangedAt: Instant,
    /** The app reminds about the application on this day. */
    @SerialName("next_step_on") val nextStepOn: LocalDate? = null,
    val note: String? = null,
)

/** The body of `PATCH /applications/{id}`. */
@Serializable
data class ApplicationPatch(
    val status: ApplicationStatus? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("next_step_on")
    val nextStepOn: Change<LocalDate> = Change.Keep,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val note: Change<String> = Change.Keep,
    /** When the user did it on the phone: the request may wait for a network for days. Null means now. */
    @SerialName("changed_at") val changedAt: Instant? = null,
)

/** The answer of `GET /applications`, the newest first. */
@Serializable
data class Applications(
    val applications: List<ApplicationSummary>,
)

@Serializable
data class ApplicationSummary(
    val id: String,
    val application: Application,
    val vacancy: VacancySummary,
)

/** What a row of the list shows. The rest is in [Vacancy]. */
@Serializable
data class VacancySummary(
    val status: VacancyStatus,
    val verdict: Verdict? = null,
    /** How many criteria the vacancy breaks. */
    @SerialName("stop_count") val stopCount: Int = 0,
    /** Only for [VacancyStatus.PAGE_UNAVAILABLE]. */
    val reason: PageProblem? = null,
    val title: String? = null,
    val company: String? = null,
    @SerialName("source_url") val sourceUrl: String? = null,
    @SerialName("created_at") val createdAt: Instant,
    @SerialName("analyzed_at") val analyzedAt: Instant? = null,
)

package com.jobhunter2.api

import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.StopFactor
import com.jobhunter2.analysis.Verdict
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** The body of `POST /vacancies` and `PUT /vacancies/{id}/text`: exactly what the user shared or pasted. */
@Serializable
data class VacancyText(
    val text: String,
)

@Serializable
data class VacancyId(
    val id: String,
)

/** The answer of `GET /vacancies/{id}`. Everything from [verdict] to [questions] is there only for [VacancyStatus.DONE]. */
@Serializable
data class Vacancy(
    val id: String,
    val status: VacancyStatus,
    /** Null when the text does not name it (spec 003, FR-1). The same for [company]. */
    val title: String? = null,
    val company: String? = null,
    val verdict: Verdict? = null,
    val facts: Facts? = null,
    @SerialName("stop_factors") val stopFactors: List<StopFactor>? = null,
    val questions: List<Field>? = null,
    /** The text that was analysed. Every accepted quote is in it. Null until the page of a link is read. */
    val text: String? = null,
    /** Only for [VacancyStatus.PAGE_UNAVAILABLE]. */
    val reason: PageProblem? = null,
    @SerialName("source_url") val sourceUrl: String? = null,
    @SerialName("analyzed_at") val analyzedAt: Instant? = null,
    /** Null only in an answer of a server older than T23. */
    val application: Application? = null,
    /** Only for [VacancyStatus.DONE]. Null also in an answer of a server older than T35. */
    @SerialName("cv_match") val cvMatch: CvMatch? = null,
)

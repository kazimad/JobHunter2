package com.jobhunter2.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Only [DONE] has facts and a verdict. */
@Serializable
enum class VacancyStatus {
    @SerialName("processing")
    PROCESSING,

    @SerialName("done")
    DONE,

    @SerialName("not_a_vacancy")
    NOT_A_VACANCY,

    @SerialName("unsupported_language")
    UNSUPPORTED_LANGUAGE,

    /** The link gave no text, see [PageProblem]. The LLM was not called. */
    @SerialName("page_unavailable")
    PAGE_UNAVAILABLE,

    /** The LLM did not answer or broke the schema (FR-15). The analysis can be repeated. */
    @SerialName("failed")
    FAILED,
}

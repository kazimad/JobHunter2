package com.jobhunter2.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Why there is no text for [VacancyStatus.PAGE_UNAVAILABLE] (spec 002, FR-14). In every case the user can paste the text. */
@Serializable
enum class PageProblem {
    /** The site refused, for example it takes us for a bot. */
    @SerialName("blocked")
    BLOCKED,

    /** `robots.txt` of the site closes the page. */
    @SerialName("forbidden_by_site")
    FORBIDDEN_BY_SITE,

    @SerialName("not_found")
    NOT_FOUND,

    @SerialName("site_error")
    SITE_ERROR,

    /** The address does not exist or is not public. */
    @SerialName("bad_link")
    BAD_LINK,

    @SerialName("unsupported_content")
    UNSUPPORTED_CONTENT,

    @SerialName("too_large")
    TOO_LARGE,

    @SerialName("no_text")
    NO_TEXT,
}

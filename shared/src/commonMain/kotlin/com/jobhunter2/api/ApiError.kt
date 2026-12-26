package com.jobhunter2.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The body of every error answer (FR-17). The app shows its own text for [code]. */
@Serializable
data class ApiError(
    /** Null in an old app that does not know the code yet. Needs `coerceInputValues` in the app's `Json`. */
    val code: ErrorCode? = null,
    @SerialName("request_id") val requestId: String = "",
)

/** Codes are only added, never renamed: an installed app keeps the old list. */
@Serializable
enum class ErrorCode {
    @SerialName("bad_request")
    BAD_REQUEST,

    /** No token or a wrong one (FR-19). */
    @SerialName("unauthorized")
    UNAUTHORIZED,

    @SerialName("not_found")
    NOT_FOUND,

    @SerialName("method_not_allowed")
    METHOD_NOT_ALLOWED,

    @SerialName("unsupported_media_type")
    UNSUPPORTED_MEDIA_TYPE,

    @SerialName("text_too_short")
    TEXT_TOO_SHORT,

    @SerialName("text_too_long")
    TEXT_TOO_LONG,

    /** The money for today is spent (FR-20). The same request can succeed tomorrow. */
    @SerialName("limit_reached")
    LIMIT_REACHED,

    /** There is nothing to compare the vacancy with (spec 006, FR-4). */
    @SerialName("no_cv")
    NO_CV,

    /** The vacancy has no facts, so it cannot be compared with the CV (spec 006, FR-3). */
    @SerialName("not_analyzed")
    NOT_ANALYZED,

    @SerialName("internal_error")
    INTERNAL_ERROR,

    /** Something the server needs does not answer. A later try can succeed. */
    @SerialName("unavailable")
    UNAVAILABLE,
}

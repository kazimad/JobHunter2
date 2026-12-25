package com.jobhunter2.app.api

sealed interface ApiResult<out T> {
    data class Ok<T>(
        val value: T,
    ) : ApiResult<T>

    data class Failed(
        val failure: ApiFailure,
    ) : ApiResult<Nothing>
}

/** What a screen can say about a failed request (spec 003, FR-8). */
sealed interface ApiFailure {
    /** The user can fix it on the screen for the token. */
    val needsToken: Boolean get() = this == NotConnected || this == WrongToken

    /** The app has no token yet, nothing was sent. */
    data object NotConnected : ApiFailure

    data object WrongToken : ApiFailure

    data object TextTooShort : ApiFailure

    data object TextTooLong : ApiFailure

    data object LimitReached : ApiFailure

    data object NotFound : ApiFailure

    /** No network, no answer in time, or the server is broken. A later try can succeed. */
    data object ServerSilent : ApiFailure

    /** A newer server answered with something that this version of the app cannot read (spec 003, NFR-5). */
    data object AppOutdated : ApiFailure

    /** [requestId] finds the request in the logs of the server. */
    data class Unknown(
        val requestId: String,
    ) : ApiFailure
}

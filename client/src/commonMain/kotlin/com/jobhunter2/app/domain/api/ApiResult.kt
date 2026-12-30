package com.jobhunter2.app.domain.api

import kotlin.time.Instant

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
    /** The user can fix it with a sign-in. */
    val needsSignIn: Boolean get() = this == SignedOut || this == SessionEnded

    /** The phone has no session, nothing was sent. */
    data object SignedOut : ApiFailure

    /** The server does not know the session any more. During a sign-in: it did not like the token of Google. */
    data object SessionEnded : ApiFailure

    /** Only during a sign-in (spec 005, FR-7). */
    data object NotInvited : ApiFailure

    /** Only during a sign-in (spec 005, NFR-1). */
    data object TooManyAttempts : ApiFailure

    data object TextTooShort : ApiFailure

    data object TextTooLong : ApiFailure

    /** The money for today is spent. The next day begins at [opensAt], null from an old server. */
    data class LimitReached(
        val opensAt: Instant? = null,
    ) : ApiFailure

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

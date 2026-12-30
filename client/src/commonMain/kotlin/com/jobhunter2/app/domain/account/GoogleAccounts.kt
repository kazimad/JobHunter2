package com.jobhunter2.app.domain.account

/** The window where the user chooses a Google account (spec 005, FR-1). Every system has its own, and so have the tests. */
interface GoogleAccounts {
    /** Google puts [nonce] into its token. */
    suspend fun ask(nonce: String): GoogleAnswer

    /** The next window offers all accounts again. */
    suspend fun forget()
}

sealed interface GoogleAnswer {
    /** Not a data class: its text would show the token (NFR-2). */
    class Token(
        val idToken: String,
    ) : GoogleAnswer

    /** The user closed the window. */
    data object Closed : GoogleAnswer

    data object NoAccount : GoogleAnswer

    data object NoAnswer : GoogleAnswer
}

package com.jobhunter2.app.domain.applications

import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.Vacancy
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

/**
 * The applications on the phone (spec 003, FR-25 and FR-26). Screens read only what is saved here. An answer of the server is saved, and
 * so is a change of the user: it is visible at once and waits for its turn to be sent.
 */
interface ApplicationRepository {
    val all: Flow<List<SavedApplication>>

    /** Some application has a date of the next step. */
    val hasSteps: Flow<Boolean>

    /** Null until the list has come for the first time. */
    val refreshedAt: Flow<Instant?>

    fun watch(id: String): Flow<OpenApplication?>

    /** Asks the server for the list. Null means that the list is fresh. */
    suspend fun refresh(): ApiFailure?

    /** Asks the server for one analysis. It has no application: that one is in [watch], with the changes that are not sent. */
    suspend fun load(id: String): ApiResult<Vacancy>

    /** Another text for the same vacancy. Null means that the server has started the analysis again, and the old result is gone. */
    suspend fun replaceText(id: String, text: String): ApiFailure?

    /** The server finds the same vacancy by its [link] and loads the page again (spec 002, FR-17). Null as in [replaceText]. */
    suspend fun loadPageAgain(id: String, link: String): ApiFailure?

    /** Null means that the server compares [id] with the CV from now on. */
    suspend fun compareWithCv(id: String): ApiFailure?

    fun change(id: String, patch: ApplicationPatch)

    fun delete(id: String)

    /** The app is open again, or there is a new session. */
    fun resume()

    /** Sends the changes one by one. Returns what has stopped it, or null when nothing waits any more. */
    suspend fun push(): ApiFailure?

    /** How many changes the server does not know yet. */
    suspend fun unsentChanges(): Int

    /** The changes of the user wait until [block] ends. */
    suspend fun <T> whileNothingIsSent(block: suspend () -> T): T

    /** Empties the phone. An answer of the server that is on its way does not come back. */
    suspend fun forgetEverything()
}

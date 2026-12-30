package com.jobhunter2.app.domain.outbox

import kotlinx.coroutines.flow.Flow
import kotlin.uuid.Uuid

/** A longer text never goes to the server. In JSON it could be larger than a request may be, and the answer would get lost. */
const val OUTGOING_TEXT_LENGTH = 40_000

/**
 * Vacancies on their way to the server (spec 002, FR-3). Every vacancy is saved first and sent after that, so neither a lost
 * network nor the death of the process loses it.
 */
interface Outbox {
    val unsent: Flow<List<Outgoing>>

    fun watch(key: String): Flow<Outgoing?>

    suspend fun find(key: String): Outgoing?

    /** [replacedKey] is the vacancy that the user has corrected. Another text is another vacancy, so it needs another key. */
    suspend fun add(text: String, key: String = Uuid.random().toString(), replacedKey: String? = null): String

    /** The user asks to send [key] once more. */
    suspend fun again(key: String)

    suspend fun delete(key: String)

    /** Waits for the vacancies that are on their way. New ones wait until [block] ends. Two calls at once would wait for each other. */
    suspend fun <T> whileNothingIsSent(block: suspend () -> T): T

    /** The app is open again, or there is a new session: a good moment for everything that waits. */
    fun resume()

    /** False when something is worth another try later. Without a session it is not: a new one calls [resume]. */
    suspend fun sendAll(): Boolean
}

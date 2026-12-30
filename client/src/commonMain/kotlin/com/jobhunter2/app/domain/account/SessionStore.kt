package com.jobhunter2.app.domain.account

import kotlinx.coroutines.flow.Flow

/** The session of this phone, and whose data are here (spec 005, FR-8 and FR-17). */
interface SessionStore {
    /** Null when nobody has signed in, or when it cannot be read any more. The server can have closed it already. */
    val session: Flow<String?>

    /** The account that owns the data on the phone. It stays when the session is lost. Null when nobody has signed in yet. */
    val owner: Flow<String?>

    suspend fun save(session: String, owner: String)

    suspend fun deleteSession()

    /** The owner too: the next person can be anybody. */
    suspend fun clear()

    /** While [block] deletes everything, no other process of the app may send or save. Android has only one process. */
    suspend fun <T> alone(block: suspend () -> T): T = block()
}

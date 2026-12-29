package com.jobhunter2.app.storage

import com.jobhunter2.app.account.SessionStore
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.outbox.Outbox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Deletes everything about the user, first on the server and then on the phone (spec 004, FR-22 and FR-23). */
class DataDeletion(
    private val api: JobHunterApi,
    private val applications: ApplicationRepository,
    private val outbox: Outbox,
    private val scope: CoroutineScope,
    private val sessions: SessionStore,
    /** The same step as in a sign-out. */
    private val clearPhone: suspend () -> Unit,
) {
    private val mutex = Mutex()

    /** Goes on when the screen is closed. A failure means that the phone still has everything. */
    suspend fun deleteEverything(): ApiFailure? =
        scope
            .async {
                mutex.withLock {
                    // What comes to the server after the deletion would stay there (FR-25).
                    sessions.alone { outbox.whileNothingIsSent { applications.whileNothingIsSent { deleteNow() } } }
                }
            }.await()

    private suspend fun deleteNow(): ApiFailure? {
        val failure = api.deleteEverything()
        if (failure == null) clearPhone()
        return failure
    }
}

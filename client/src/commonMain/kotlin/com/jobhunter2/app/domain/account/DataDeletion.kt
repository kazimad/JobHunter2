package com.jobhunter2.app.domain.account

import com.jobhunter2.app.domain.account.Account
import com.jobhunter2.app.domain.account.SessionStore
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.profile.ProfileRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Deletes everything about the user, first on the server and then on the phone (spec 004, FR-22 and FR-23). */
@Inject
@SingleIn(AppScope::class)
class DataDeletion(
    private val profiles: ProfileRepository,
    private val applications: ApplicationRepository,
    private val outbox: Outbox,
    private val scope: CoroutineScope,
    private val sessions: SessionStore,
    private val account: Account,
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
        val failure = profiles.deleteEverything()
        if (failure == null) account.clearPhone()
        return failure
    }
}

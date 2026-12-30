package com.jobhunter2.app.data.outbox

import com.jobhunter2.app.data.api.JobHunterApi
import com.jobhunter2.app.data.storage.RoomApplicationRepository
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult
import com.jobhunter2.app.domain.outbox.Network
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.outbox.Outgoing
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.domain.outbox.SendingSchedule
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.uuid.Uuid

/**
 * There are two ways to send. [scope] does it at once, while the user is looking. [schedule] asks the system to call [sendAll]
 * when there is a network, even if the app is closed. When both take the same vacancy, the second one waits and finds it sent.
 */
@Inject
@SingleIn(AppScope::class)
class RoomOutbox(
    private val dao: OutgoingDao,
    private val api: JobHunterApi,
    private val applications: RoomApplicationRepository,
    private val scope: CoroutineScope,
    private val network: Network,
    private val schedule: SendingSchedule,
    private val clock: Clock = Clock.System,
) : Outbox {
    /** One for every vacancy. Read and changed only inside [access]. */
    private val locks = mutableMapOf<String, Mutex>()
    private val access = Mutex()

    /** A sending takes one place. [whileNothingIsSent] takes all of them. */
    private val places = Semaphore(PLACES)

    override val unsent: Flow<List<Outgoing>> = dao.watchUnsent().map { rows -> rows.map { it.toOutgoing() } }

    override fun watch(key: String): Flow<Outgoing?> = dao.watch(key).map { it?.toOutgoing() }

    override suspend fun find(key: String): Outgoing? = dao.find(key)?.toOutgoing()

    override suspend fun add(text: String, key: String, replacedKey: String?): String {
        val now = clock.now()
        dao.deleteSentBefore((now - KEEP_SENT).toEpochMilliseconds())
        val outgoing = OutgoingRow(key, text, now.toEpochMilliseconds())
        if (replacedKey == null) dao.insert(outgoing) else dao.replace(replacedKey, outgoing)
        start(key)
        return key
    }

    override suspend fun again(key: String) {
        dao.find(key)?.takeIf { it.status != OutgoingStatus.SENT }?.let {
            dao.update(it.copy(status = OutgoingStatus.NEW, requestId = null, opensAt = null))
            start(key)
        }
    }

    override suspend fun delete(key: String) = dao.delete(key)

    override suspend fun <T> whileNothingIsSent(block: suspend () -> T): T {
        var taken = 0
        try {
            repeat(PLACES) {
                places.acquire()
                taken++
            }
            return block()
        } finally {
            repeat(taken) { places.release() }
        }
    }

    override fun resume() {
        scope.launch {
            if (dao.unsent().none { it.status.isAutomatic }) return@launch
            schedule.ask()
            sendAll()
        }
    }

    override suspend fun sendAll(): Boolean {
        dao.unsent().filter { it.status.isAutomatic }.forEach { send(it.key) }
        return dao.unsent().none { it.status in TRY_LATER }
    }

    private fun start(key: String) {
        schedule.ask()
        scope.launch { send(key) }
    }

    private suspend fun send(key: String) = lock(key).withLock { places.withPermit { sendNow(key) } }

    private suspend fun lock(key: String) = access.withLock { locks.getOrPut(key) { Mutex() } }

    private suspend fun sendNow(key: String) {
        // First the session and then the vacancy. Another person comes in the other order: the old vacancies are deleted and then the
        // session is new. So a vacancy of one person never goes to the account of another (spec 005, FR-17).
        val session = api.session()
        val outgoing = dao.find(key)?.takeIf { it.status.isAutomatic } ?: return
        val result =
            applications.pushDeletions()?.let { ApiResult.Failed(it) }
                ?: api.createVacancy(outgoing.text, Uuid.parse(key), session)
        // First there and then here: the vacancy is never missing in the list.
        if (result is ApiResult.Ok) applications.accepted(result.value.id, isStillHere = { dao.find(key) != null })
        dao.update(
            when (result) {
                is ApiResult.Ok ->
                    outgoing.copy(
                        text = "",
                        status = OutgoingStatus.SENT,
                        requestId = null,
                        vacancyId = result.value.id,
                    )
                is ApiResult.Failed ->
                    outgoing.copy(
                        status = status(result.failure),
                        requestId = (result.failure as? ApiFailure.Unknown)?.requestId,
                        opensAt = (result.failure as? ApiFailure.LimitReached)?.opensAt?.toEpochMilliseconds(),
                    )
            },
        )
    }

    private fun status(failure: ApiFailure): OutgoingStatus =
        when (failure) {
            ApiFailure.SignedOut -> OutgoingStatus.NOT_CONNECTED
            ApiFailure.SessionEnded -> OutgoingStatus.WRONG_TOKEN
            ApiFailure.TextTooShort -> OutgoingStatus.TEXT_TOO_SHORT
            ApiFailure.TextTooLong -> OutgoingStatus.TEXT_TOO_LONG
            is ApiFailure.LimitReached -> OutgoingStatus.LIMIT_REACHED
            ApiFailure.ServerSilent ->
                if (network.isOnline()) OutgoingStatus.SERVER_SILENT else OutgoingStatus.NO_NETWORK
            ApiFailure.AppOutdated -> OutgoingStatus.APP_OUTDATED
            ApiFailure.NotFound, ApiFailure.NotInvited, ApiFailure.TooManyAttempts, is ApiFailure.Unknown ->
                OutgoingStatus.UNKNOWN
        }

    private companion object {
        /** An open screen may still look for the id of its analysis. */
        val KEEP_SENT = 7.days

        /** More vacancies at once than anybody shares. */
        const val PLACES = 16
        val TRY_LATER = setOf(OutgoingStatus.NEW, OutgoingStatus.NO_NETWORK, OutgoingStatus.SERVER_SILENT)
    }
}

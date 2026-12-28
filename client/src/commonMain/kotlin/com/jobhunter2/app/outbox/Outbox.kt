package com.jobhunter2.app.outbox

import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.api.ApiResult
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.storage.ApplicationRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.uuid.Uuid

/** A longer text never goes to the server. In JSON it could be larger than a request may be, and the answer would get lost. */
const val OUTGOING_TEXT_LENGTH = 40_000

/**
 * Vacancies on their way to the server (spec 002, FR-3). Every vacancy is saved first and sent after that, so neither a lost
 * network nor the death of the process loses it.
 *
 * There are two ways to send. [scope] does it at once, while the user is looking. [schedule] asks the system to call [sendAll]
 * when there is a network, even if the app is closed. When both take the same vacancy, the second one waits and finds it sent.
 */
class Outbox(
    private val dao: OutgoingDao,
    private val api: JobHunterApi,
    private val applications: ApplicationRepository,
    private val scope: CoroutineScope,
    private val isOnline: () -> Boolean,
    private val schedule: () -> Unit,
    private val clock: Clock = Clock.System,
) {
    /** One for every vacancy. Read and changed only inside [access]. */
    private val locks = mutableMapOf<String, Mutex>()
    private val access = Mutex()

    /** A sending takes one place. [whileNothingIsSent] takes all of them. */
    private val places = Semaphore(PLACES)

    val unsent: Flow<List<Outgoing>> = dao.watchUnsent()

    fun watch(key: String): Flow<Outgoing?> = dao.watch(key)

    suspend fun find(key: String): Outgoing? = dao.find(key)

    /** [replacedKey] is the vacancy that the user has corrected. Another text is another vacancy, so it needs another key. */
    suspend fun add(text: String, key: String = Uuid.random().toString(), replacedKey: String? = null): String {
        val now = clock.now()
        dao.deleteSentBefore((now - KEEP_SENT).toEpochMilliseconds())
        val outgoing = Outgoing(key, text, now.toEpochMilliseconds())
        if (replacedKey == null) dao.insert(outgoing) else dao.replace(replacedKey, outgoing)
        start(key)
        return key
    }

    /** The user asks to send [key] once more. */
    suspend fun again(key: String) {
        dao.find(key)?.takeIf { it.status != OutgoingStatus.SENT }?.let {
            dao.update(it.copy(status = OutgoingStatus.NEW, requestId = null, opensAt = null))
            start(key)
        }
    }

    suspend fun delete(key: String) = dao.delete(key)

    /** Waits for the vacancies that are on their way. New ones wait until [block] ends. Two calls at once would wait for each other. */
    suspend fun <T> whileNothingIsSent(block: suspend () -> T): T {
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

    /** The app is open again, or there is a new session: a good moment for everything that waits. */
    fun resume() {
        scope.launch {
            if (dao.unsent().none { it.status.isAutomatic }) return@launch
            schedule()
            sendAll()
        }
    }

    /** False when something is worth another try later. Without a session it is not: a new one calls [resume]. */
    suspend fun sendAll(): Boolean {
        dao.unsent().filter { it.status.isAutomatic }.forEach { send(it.key) }
        return dao.unsent().none { it.status in TRY_LATER }
    }

    private fun start(key: String) {
        schedule()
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
            ApiFailure.ServerSilent -> if (isOnline()) OutgoingStatus.SERVER_SILENT else OutgoingStatus.NO_NETWORK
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

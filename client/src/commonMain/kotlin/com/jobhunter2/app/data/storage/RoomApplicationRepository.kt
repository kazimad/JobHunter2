package com.jobhunter2.app.data.storage

import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.data.api.JobHunterApi
import com.jobhunter2.app.data.profile.OldAnswers
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult
import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.domain.applications.OpenApplication
import com.jobhunter2.app.domain.applications.SavedApplication
import com.jobhunter2.app.domain.outbox.SendingSchedule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

class RoomApplicationRepository(
    private val dao: ApplicationDao,
    private val api: JobHunterApi,
    private val scope: CoroutineScope,
    /** Asks the system to call [push]. */
    private val schedule: SendingSchedule,
    /** Empties the database and its files. */
    private val clearTables: suspend () -> Unit,
    private val clock: Clock = Clock.System,
) : ApplicationRepository,
    OldAnswers {
    /** Nobody waits for the network inside, so the changes are saved in the order of the calls. */
    private val writes = Mutex()

    /** The answer to an old request must not come after the answer to a new one. */
    private val refreshing = Mutex()

    /** Two senders would mix the order. */
    private val sending = Mutex()

    /** Another number means that an answer to an earlier request can be out of date. Read and changed only inside [writes]. */
    private var version = 0

    override val all: Flow<List<SavedApplication>> = dao.watchAll().map { rows -> rows.map { it.toApplication() } }

    override val hasSteps: Flow<Boolean> =
        all.map { rows -> rows.any { it.summary.application.nextStepOn != null } }.distinctUntilChanged()

    override val refreshedAt: Flow<Instant?> = dao.watchRefresh().map { it?.let(Instant::fromEpochMilliseconds) }

    override fun watch(id: String): Flow<OpenApplication?> = dao.watch(id).map { it?.toApplication() }

    override suspend fun refresh(): ApiFailure? {
        val result =
            refreshing.withLock {
                fetch({ api.applications() }) { dao.replaceAll(it.applications, clock.now()) }
            }
        return (result as? ApiResult.Failed)?.failure
    }

    override suspend fun load(id: String): ApiResult<Vacancy> {
        // The server still has it, but for the user it is gone.
        if (dao.changes().any { it.applicationId == id && it.patch == null }) {
            return ApiResult.Failed(
                ApiFailure.NotFound,
            )
        }
        return when (val result = fetch({ api.vacancy(id) }) { dao.save(it, clock.now()) }) {
            is ApiResult.Ok -> ApiResult.Ok(result.value.copy(application = null))
            is ApiResult.Failed -> {
                if (result.failure == ApiFailure.NotFound) gone(id)
                result
            }
        }
    }

    /** An answer that something has overtaken is not saved: a new one is on its way. */
    private suspend fun <T> fetch(request: suspend () -> ApiResult<T>, save: suspend (T) -> Unit): ApiResult<T> {
        while (true) {
            val before = writes.withLock { version }
            val result = request()
            if (result !is ApiResult.Ok) return result
            writes.withLock {
                if (version == before) {
                    save(result.value)
                    return result
                }
            }
        }
    }

    override fun change(id: String, patch: ApplicationPatch) = enqueue { dao.change(id, patch, clock.now()) }

    override fun delete(id: String) = enqueue { dao.deleteLater(id) }

    /** Starts at once and in the scope of the app: the user can leave the screen right after a tap. */
    private fun enqueue(save: suspend () -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            writes.withLock { save() }
            schedule.ask()
            push()
        }
    }

    override fun resume() {
        scope.launch {
            if (dao.changes().isEmpty()) return@launch
            schedule.ask()
            push()
        }
    }

    override suspend fun push(): ApiFailure? =
        sending.withLock {
            var failure: ApiFailure? = null
            while (failure == null) {
                val change = dao.changes().firstOrNull() ?: break
                failure = send(change)
            }
            failure
        }

    private suspend fun send(change: PendingChange): ApiFailure? {
        val id = change.applicationId
        val failure =
            if (change.patch == null) {
                // A deleted application can be gone from the server already.
                api.deleteVacancy(id) ?: ApiFailure.NotFound
            } else {
                when (val result = api.changeApplication(id, change.patch)) {
                    is ApiResult.Ok -> return null.also { write { dao.finish(change, result.value, clock.now()) } }
                    is ApiResult.Failed -> result.failure
                }
            }
        when {
            failure == ApiFailure.NotFound -> gone(id)
            failure == ApiFailure.ServerSilent || failure.needsSignIn -> return failure
            else -> {
                // The server will never take it, and the others must not wait for it. The list shows what the server has.
                write { dao.deleteChange(change.number) }
                refresh()
            }
        }
        return null
    }

    /**
     * A new vacancy must come to the server after the deletions: the same link would find the old application, and that one is
     * deleted a moment later. Returns what has stopped them.
     */
    suspend fun pushDeletions(): ApiFailure? = if (dao.changes().any { it.patch == null }) push() else null

    /**
     * The server has accepted a vacancy. It is in the list from now on, even if the network is lost right after that. But not when the
     * user has signed out in the meantime, that is what [isStillHere] is for: the next person must not see it.
     */
    suspend fun accepted(id: String, isStillHere: suspend () -> Boolean = { true }) {
        write {
            if (isStillHere() &&
                dao.find(id) == null
            ) {
                dao.save(Vacancy(id, VacancyStatus.PROCESSING), clock.now())
            }
        }
        scope.launch { refresh() }
    }

    /** The server has started the analysis of [id] again. The old result is out of date from now on. */
    suspend fun startedAgain(id: String) {
        write {
            // The user can have deleted it or signed out.
            val link = (dao.find(id) ?: return@write).summary.vacancy.sourceUrl
            dao.save(Vacancy(id, VacancyStatus.PROCESSING, sourceUrl = link), clock.now())
        }
    }

    /** The server does not have it any more, so it leaves the phone too (FR-26). */
    suspend fun gone(id: String) = write { dao.forget(id) }

    override suspend fun criteriaSaved() {
        write { dao.outdateAll() }
        scope.launch { refresh() }
    }

    override suspend fun replaceText(id: String, text: String): ApiFailure? =
        startedAgain(id, api.replaceText(id, text))

    override suspend fun loadPageAgain(id: String, link: String): ApiFailure? =
        startedAgain(id, api.createVacancy(link, Uuid.random(), api.session()))

    private suspend fun startedAgain(id: String, answer: ApiResult<*>): ApiFailure? {
        if (answer is ApiResult.Failed) {
            if (answer.failure == ApiFailure.NotFound) gone(id)
            return answer.failure
        }
        startedAgain(id)
        return null
    }

    override suspend fun compareWithCv(id: String): ApiFailure? {
        val failure = api.compareWithCv(id)
        if (failure == null) write { dao.comparisonStarted(id) }
        return failure
    }

    override suspend fun cvSaved() = write { dao.forgetComparisons() }

    override suspend fun unsentChanges(): Int = dao.changes().size

    override suspend fun <T> whileNothingIsSent(block: suspend () -> T): T = sending.withLock { block() }

    override suspend fun forgetEverything() = write(clearTables)

    private suspend fun write(save: suspend () -> Unit) {
        writes.withLock {
            save()
            version++
        }
    }
}

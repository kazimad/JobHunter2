package com.jobhunter2.app.data.storage

import com.jobhunter2.app.data.outbox.OutgoingDao
import com.jobhunter2.app.data.outbox.OutgoingRow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest

// On an iPhone the window "Share" is another process. Room does not see what another process has written, only a new query does (ADR-036).
// So every query that somebody watches starts again when a new number of looks comes: when the app is open again.

internal fun ApplicationDao.readAgain(looks: Flow<Int>): ApplicationDao = ApplicationsReadAgain(this, looks)

internal fun OutgoingDao.readAgain(looks: Flow<Int>): OutgoingDao = OutgoingReadAgain(this, looks)

private class ApplicationsReadAgain(
    private val dao: ApplicationDao,
    private val looks: Flow<Int>,
) : ApplicationDao by dao {
    override fun watchAll(): Flow<List<SavedApplicationRow>> = looks.andThen { dao.watchAll() }

    override fun watchRefresh(): Flow<Long?> = looks.andThen { dao.watchRefresh() }

    override fun watch(id: String): Flow<OpenApplicationRow?> = looks.andThen { dao.watch(id) }
}

private class OutgoingReadAgain(
    private val dao: OutgoingDao,
    private val looks: Flow<Int>,
) : OutgoingDao by dao {
    override fun watch(key: String): Flow<OutgoingRow?> = looks.andThen { dao.watch(key) }

    override fun watchUnsent(): Flow<List<OutgoingRow>> = looks.andThen { dao.watchUnsent() }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun <T> Flow<Int>.andThen(query: () -> Flow<T>): Flow<T> = flatMapLatest { query() }

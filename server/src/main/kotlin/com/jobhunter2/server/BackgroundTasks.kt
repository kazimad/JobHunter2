package com.jobhunter2.server

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/** Runs a few tasks at the same time (ADR-011). Their state is in the database, so [close] may interrupt them. */
internal class BackgroundTasks<T : Any>(
    private val run: suspend (T) -> Unit,
) : AutoCloseable {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Default)
    private val permits = Semaphore(MAX_PARALLEL)
    private val active = ConcurrentHashMap.newKeySet<T>()

    /** Returns at once. A task that is already running is not started again. */
    fun start(task: T) {
        if (!active.add(task)) return
        scope.launch {
            try {
                permits.withPermit { run(task) }
            } finally {
                active.remove(task)
            }
        }
    }

    override fun close() = runBlocking { job.cancelAndJoin() }

    private companion object {
        const val MAX_PARALLEL = 4
    }
}

/** A task that kills the server would be paid for again after every restart (FR-18). */
internal const val MAX_ATTEMPTS = 3

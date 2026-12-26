package com.jobhunter2.server

import com.jobhunter2.api.MatchStatus
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.Matching
import com.jobhunter2.server.db.MatchStore
import com.jobhunter2.server.db.MatchTask
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

/** Compares vacancies with the CV in the background, after their analysis and apart from it (spec 006, ADR-025). */
class MatchRunner(
    private val store: MatchStore,
    private val match: suspend (vacancy: String, cv: String) -> Matching,
) : AutoCloseable {
    private val log = LoggerFactory.getLogger(MatchRunner::class.java)
    private val tasks = BackgroundTasks(::run)

    /** Returns at once. A comparison that is already running or finished is not repeated. */
    fun start(task: MatchTask) = tasks.start(task)

    /** Takes the comparisons that the last stop of the server interrupted (FR-24). */
    suspend fun resume() = store.unfinished().forEach(::start)

    /** Interrupted comparisons stay `processing`, the next [resume] takes them. */
    override fun close() = tasks.close()

    private suspend fun run(task: MatchTask) {
        // The money is spent as soon as the LLM has answered, whatever happens to the result after that (FR-26).
        var record: LlmRecord? = null
        try {
            val input = store.begin(task) ?: return
            if (input.attempt > MAX_ATTEMPTS) {
                log.error("Comparison of {} was interrupted {} times", task.vacancy, MAX_ATTEMPTS)
                return saveCrash(task, record)
            }
            val result = match(input.text, input.cv)
            record = result.record
            when (result) {
                is Matching.Done -> {
                    store.saveDone(task, input.cv, result)
                    log(task, MatchStatus.DONE, result.record)
                }

                is Matching.Failed -> {
                    store.saveFailed(task, result.record)
                    log(task, MatchStatus.FAILED, result.record)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.error("Comparison of {} crashed: {}", task.vacancy, e.withoutMessages())
            saveCrash(task, record)
        }
    }

    private suspend fun saveCrash(task: MatchTask, record: LlmRecord?) =
        try {
            store.saveFailed(task, record)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The row stays `processing`: a repeated request or the next start takes it.
            log.error("Comparison of {} is not saved: {}", task.vacancy, e.withoutMessages())
        }

    private fun log(task: MatchTask, status: MatchStatus, record: LlmRecord) =
        with(record) {
            log.info(
                "Comparison of {}: {}, {} calls, ${'$'}{}, {} ms, error {}",
                task.vacancy,
                status,
                calls,
                costUsd,
                durationMs,
                error,
            )
        }
}

package com.jobhunter2.server

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.checkPageText
import com.jobhunter2.pages.LoadedPage
import com.jobhunter2.rules.evaluate
import com.jobhunter2.server.db.AnalysisTask
import com.jobhunter2.server.db.VacancyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

/** Loads pages and analyses vacancies in the background (ADR-011, ADR-013). The state is in the database, so a restart loses nothing. */
class AnalysisRunner(
    private val store: VacancyStore,
    private val criteria: Criteria,
    private val loadPage: suspend (link: String) -> LoadedPage,
    private val extract: suspend (text: String) -> Extraction,
) : AutoCloseable {
    private val log = LoggerFactory.getLogger(AnalysisRunner::class.java)
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Default)
    private val permits = Semaphore(MAX_PARALLEL)
    private val active = ConcurrentHashMap.newKeySet<AnalysisTask>()

    /** Returns at once. A task that is already running or finished is not repeated. */
    fun start(task: AnalysisTask) {
        if (!active.add(task)) return
        scope.launch {
            try {
                permits.withPermit { run(task) }
            } finally {
                active.remove(task)
            }
        }
    }

    /** Brings saved verdicts in line with the criteria and the rules of this server (ADR-012). The LLM is not called. */
    suspend fun recalculate() {
        val updated = store.recalculate(criteria) { evaluate(it, criteria) }
        log.info("Verdicts computed again, {} were out of date", updated)
    }

    /** Takes the analyses that the last stop of the server interrupted. */
    suspend fun resume() = store.unfinished().forEach(::start)

    /** Interrupted analyses stay `processing`, the next [resume] takes them. */
    override fun close() = runBlocking { job.cancelAndJoin() }

    private suspend fun run(task: AnalysisTask) {
        try {
            val input = store.begin(task) ?: return
            if (input.attempt > MAX_ATTEMPTS) {
                log.error("Analysis {} was interrupted {} times", task.id, MAX_ATTEMPTS)
                return saveCrash(task)
            }
            // A row has a text or a link, the database checks it.
            val text = input.text ?: textOfPage(task, input.sourceUrl!!) ?: return
            save(task, extract(text))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.error("Analysis {} crashed: {}", task.id, e.withoutMessages())
            saveCrash(task)
        }
    }

    /** Null when there is nothing to analyse. The result is saved then. */
    private suspend fun textOfPage(task: AnalysisTask, link: String): String? {
        val page = loadPage(link)
        val text = page.text.orEmpty().storable()
        val problem = page.problem ?: checkPageText(text)
        log.info(
            "Page of {}: {}, {} bytes, {} ms, {}",
            task.id,
            page.site,
            page.sizeBytes,
            page.durationMs,
            problem ?: "read",
        )
        if (problem != null) {
            store.savePageProblem(task, page, problem)
            return null
        }
        return text.takeIf { store.savePageText(task, page, text) }
    }

    private suspend fun save(task: AnalysisTask, result: Extraction) =
        when (result) {
            is Extraction.Done -> {
                val analysis = evaluate(result.facts, criteria)
                store.saveDone(task, result, analysis, criteria)
                log(task, VacancyStatus.DONE, result.record)
            }

            is Extraction.NotAVacancy -> saveWithoutVerdict(task, VacancyStatus.NOT_A_VACANCY, result.record)

            is Extraction.UnsupportedLanguage ->
                saveWithoutVerdict(
                    task,
                    VacancyStatus.UNSUPPORTED_LANGUAGE,
                    result.record,
                )

            is Extraction.Failed -> saveWithoutVerdict(task, VacancyStatus.FAILED, result.record)

            // The API makes the same check before it saves a text.
            is Extraction.Rejected -> error("A text of a wrong length was saved")
        }

    private suspend fun saveWithoutVerdict(task: AnalysisTask, status: VacancyStatus, record: LlmRecord) {
        store.saveWithoutVerdict(task, status, record)
        log(task, status, record)
    }

    private suspend fun saveCrash(task: AnalysisTask) =
        try {
            store.saveWithoutVerdict(task, VacancyStatus.FAILED, record = null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The row stays `processing`: a repeated request or the next start takes it.
            log.error("Analysis {} is not saved: {}", task.id, e.withoutMessages())
        }

    private fun log(task: AnalysisTask, status: VacancyStatus, record: LlmRecord) =
        with(record) {
            log.info(
                "Analysis {}: {}, {} calls, ${'$'}{}, {} ms, error {}",
                task.id,
                status,
                calls,
                costUsd,
                durationMs,
                error,
            )
        }

    private companion object {
        const val MAX_PARALLEL = 4

        /** An analysis that kills the server would be paid for again after every restart (FR-18). */
        const val MAX_ATTEMPTS = 3
    }
}

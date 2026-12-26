package com.jobhunter2.server

import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.checkPageText
import com.jobhunter2.pages.LoadedPage
import com.jobhunter2.server.db.AnalysisTask
import com.jobhunter2.server.db.MatchTask
import com.jobhunter2.server.db.VacancyStore
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

/** Loads pages and analyses vacancies in the background (ADR-011, ADR-013). The state is in the database, so a restart loses nothing. */
class AnalysisRunner(
    private val store: VacancyStore,
    private val loadPage: suspend (link: String) -> LoadedPage,
    private val extract: suspend (text: String) -> Extraction,
    /** Takes the comparison with the CV that a finished analysis began (spec 006, FR-1). */
    private val startMatch: (MatchTask) -> Unit,
) : AutoCloseable {
    private val log = LoggerFactory.getLogger(AnalysisRunner::class.java)
    private val tasks = BackgroundTasks(::run)

    /** Returns at once. A task that is already running or finished is not repeated. */
    fun start(task: AnalysisTask) = tasks.start(task)

    /** Takes the analyses that the last stop of the server interrupted. */
    suspend fun resume() = store.unfinished().forEach(::start)

    /** Interrupted analyses stay `processing`, the next [resume] takes them. */
    override fun close() = tasks.close()

    private suspend fun run(task: AnalysisTask) {
        // The money is spent as soon as the LLM has answered, whatever happens to the result after that (FR-16).
        var record: LlmRecord? = null
        try {
            val input = store.begin(task) ?: return
            if (input.attempt > MAX_ATTEMPTS) {
                log.error("Analysis {} was interrupted {} times", task.id, MAX_ATTEMPTS)
                return saveCrash(task, record)
            }
            // A row has a text or a link, the database checks it.
            val text = input.text ?: textOfPage(task, input.sourceUrl!!) ?: return
            val result = extract(text)
            record = result.recordOrNull()
            save(task, result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.error("Analysis {} crashed: {}", task.id, e.withoutMessages())
            saveCrash(task, record)
        }
    }

    /** Null when there is nothing to analyse. The result is saved then. */
    private suspend fun textOfPage(task: AnalysisTask, link: String): String? {
        val page = loadPage(link)
        val text = page.text.orEmpty().storable()
        val problem = page.problem ?: checkPageText(text)
        // The site is only in the journal: the deletion of the user's data cannot reach the logs (spec 002, FR-16).
        log.info(
            "Page of {}: {} bytes, {} ms, {}",
            task.id,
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
                val match = store.saveDone(task, result)
                log(task, VacancyStatus.DONE, result.record)
                match?.let(startMatch)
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

    private suspend fun saveCrash(task: AnalysisTask, record: LlmRecord?) =
        try {
            store.saveWithoutVerdict(task, VacancyStatus.FAILED, record)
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
}

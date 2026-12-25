package com.jobhunter2.server.db

import com.jobhunter2.analysis.Analysis
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.wireName
import com.jobhunter2.api.PageProblem
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.pages.LoadedPage
import com.jobhunter2.pages.linkKey
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

/** One text of one vacancy. A new text of the same vacancy has the next [revision] (ADR-011). */
data class AnalysisTask(
    val id: UUID,
    val revision: Int,
)

/** What an analysis starts from. [text] is null when the page of [sourceUrl] is not read yet. */
data class TaskInput(
    val text: String?,
    val sourceUrl: String?,
    /** One for the first time. More when a stop of the server interrupted the previous attempts. */
    val attempt: Int,
)

/** Checks of the limit wait for each other on this lock. Any number that no other lock uses. */
internal const val LIMIT_LOCK = 1L

/** A new analysis does not fit into the money for today (FR-20). Nothing is saved. */
class LimitReachedException : Exception()

/** [isReady] means that the link was analysed before, and nothing has to be done. */
data class LinkTask(
    val task: AnalysisTask,
    val isReady: Boolean,
)

/** [title], [company], [facts] and [analysis] are there only for [VacancyStatus.DONE]. */
data class StoredVacancy(
    val id: UUID,
    val text: String?,
    val sourceUrl: String?,
    val status: VacancyStatus,
    val reason: PageProblem?,
    val analyzedAt: Instant?,
    val title: String?,
    val company: String?,
    val facts: Facts?,
    val analysis: Analysis?,
)

/** Reads and writes vacancies, their facts and verdicts, and the journal of analyses. */
class VacancyStore(
    private val database: Database,
    private val dailyLimitUsd: BigDecimal,
) {
    /** A known [key] returns the vacancy that it created and changes nothing (spec 002, AC-18). */
    suspend fun create(text: String, sourceUrl: String? = null, key: UUID? = null): AnalysisTask =
        database.transaction { connection ->
            connection
                .queryOne(
                    """
                insert into vacancies (text, source_url, idempotency_key) values (?, ?, ?)
                on conflict (idempotency_key) do nothing
                returning id, revision
                """,
                    text,
                    sourceUrl,
                    key,
                    read = ::readTask,
                )?.also { connection.checkLimit() }
                ?: connection.findByKey(key)!!
        }

    /**
     * Finds the vacancy of this link or creates it without a text (spec 002, FR-17).
     * After a refusal of the site the same row waits for a new loading. After a failure of the LLM its text is analysed again.
     */
    suspend fun createFromLink(link: String, key: UUID? = null): LinkTask =
        database.transaction { connection ->
            val linkKey = linkKey(link)
            connection.findByKey(key)?.let { return@transaction LinkTask(it, isReady = false) }
            val created =
                connection.queryOne(
                    """
                    insert into vacancies (source_url, link_key, idempotency_key) values (?, ?, ?)
                    on conflict do nothing
                    returning id, revision
                    """,
                    link,
                    linkKey,
                    key,
                    read = ::readTask,
                )
                    // The new key replaces the old one: the app can repeat this request too.
                    ?: connection.queryOne(
                        """
                        update vacancies
                        set status = 'processing', reason = null, analyzed_at = null, revision = revision + 1, attempts = 0,
                            idempotency_key = coalesce(?, idempotency_key)
                        where link_key = ? and status in ('page_unavailable', 'failed')
                        returning id, revision
                        """,
                        key,
                        linkKey,
                        read = ::readTask,
                    )
            if (created != null) {
                connection.checkLimit()
                return@transaction LinkTask(created, isReady = false)
            }
            connection.queryOne(
                "select id, revision, status <> 'processing' as is_ready from vacancies where link_key = ?",
                linkKey,
            ) { LinkTask(readTask(it), it.getBoolean("is_ready")) }
                // The same key came twice at the same time.
                ?: LinkTask(connection.findByKey(key)!!, isReady = false)
        }

    private fun Connection.findByKey(key: UUID?): AnalysisTask? =
        queryOne("select id, revision from vacancies where idempotency_key = ?", key, read = ::readTask)

    /**
     * Prepares the vacancy for a new analysis. The first link stays (spec 002, FR-15). Returns null when there is no such vacancy.
     * The same text during its analysis changes nothing.
     */
    suspend fun replaceText(id: UUID, text: String, sourceUrl: String? = null): AnalysisTask? =
        database.transaction { connection ->
            val replaced =
                connection.queryOne(
                    """
                    update vacancies
                    set text = ?, source_url = coalesce(source_url, ?), status = 'processing', reason = null,
                        revision = revision + 1, attempts = 0, analyzed_at = null
                    where id = ? and not (status = 'processing' and text is not distinct from ?)
                    returning id, revision
                    """,
                    text,
                    sourceUrl,
                    id,
                    text,
                    read = ::readTask,
                )
            // The verdict goes with the facts.
            if (replaced != null) {
                connection.update("delete from facts where vacancy_id = ?", id)
                connection.checkLimit()
            }
            replaced ?: connection.queryOne("select id, revision from vacancies where id = ?", id, read = ::readTask)
        }

    /**
     * Call it after the new analysis is written: it counts too, and the exception undoes it.
     * The lock lives until the end of the transaction. Without it, two requests at once would not see each other.
     */
    private fun Connection.checkLimit() {
        query("select pg_advisory_xact_lock(?)", LIMIT_LOCK) {}
        val (spent, running) =
            queryOne(
                """
                select
                    (select coalesce(sum(case when error = 'timeout' then greatest(cost_usd, ?) else cost_usd end), 0)
                     from llm_runs where finished_at >= date_trunc('day', now(), 'UTC')) as spent,
                    (select count(*) from vacancies where status = 'processing') as running
                """,
                EXPECTED_COST_USD,
            ) { it.getBigDecimal("spent") to it.getBigDecimal("running") }!!
        if (spent + running * EXPECTED_COST_USD > dailyLimitUsd) {
            log.warn("The daily limit is reached: {} of {} USD, {} analyses run", spent, dailyLimitUsd, running.dec())
            throw LimitReachedException()
        }
    }

    suspend fun find(id: UUID): StoredVacancy? =
        database.transaction { connection ->
            connection.queryOne(
                """
                select v.id, v.text, v.source_url, v.status, v.reason, v.analyzed_at,
                       f.title, f.company, f.facts, r.verdict, r.stop_factors, r.questions
                from vacancies v
                left join facts f on f.vacancy_id = v.id
                left join verdicts r on r.vacancy_id = v.id
                where v.id = ?
                """,
                id,
                read = ::readVacancy,
            )
        }

    /** The oldest first. */
    suspend fun unfinished(): List<AnalysisTask> =
        database.transaction {
            it.query("select id, revision from vacancies where status = 'processing' order by id", read = ::readTask)
        }

    /** Counts one more attempt. Null when the analysis is not needed any more: it is finished, or the text was replaced. */
    suspend fun begin(task: AnalysisTask): TaskInput? =
        database.transaction { connection ->
            connection.queryOne(
                """
                update vacancies set attempts = attempts + 1
                where id = ? and revision = ? and status = 'processing'
                returning text, source_url, attempts
                """,
                task.id,
                task.revision,
            ) { TaskInput(it.getString("text"), it.getString("source_url"), it.getInt("attempts")) }
        }

    /**
     * Keeps the text of a loaded page, so a restart does not load it again (spec 002, AC-35).
     * Returns false when the page is not needed any more: the user has sent a text.
     */
    suspend fun savePageText(task: AnalysisTask, page: LoadedPage, text: String): Boolean =
        database.transaction { connection ->
            connection.addToJournal(task.id, page, problem = null)
            connection.update(
                "update vacancies set text = ? where id = ? and revision = ? and status = 'processing'",
                text,
                task.id,
                task.revision,
            ) == 1
        }

    /** The link gave no text. [problem] is not always from [page]: its text can be too short or too long. */
    suspend fun savePageProblem(task: AnalysisTask, page: LoadedPage, problem: PageProblem) {
        database.transaction { connection ->
            connection.addToJournal(task.id, page, problem)
            connection.finish(task, VacancyStatus.PAGE_UNAVAILABLE, problem)
        }
    }

    /** For a replaced text only the journal gets a row (AC-35). */
    suspend fun saveDone(task: AnalysisTask, result: Extraction.Done, analysis: Analysis, criteria: Criteria) {
        database.transaction { connection ->
            val run = connection.addToJournal(task.id, result.record)
            if (!connection.finish(task, VacancyStatus.DONE)) return@transaction
            connection.update(
                "insert into facts (vacancy_id, llm_run_id, title, company, facts) values (?, ?, ?, ?, ?::jsonb)",
                task.id,
                run,
                result.title,
                result.company,
                json.encodeToString(result.facts),
            )
            connection.update(
                """
                insert into verdicts (vacancy_id, verdict, stop_factors, questions, criteria)
                values (?, ?, ?::jsonb, ?::jsonb, ?::jsonb)
                """,
                task.id,
                analysis.verdict.wireName,
                json.encodeToString(analysis.stopFactors),
                json.encodeToString(analysis.questions),
                json.encodeToString(criteria),
            )
        }
    }

    /** The analysis ended without a verdict. [record] is null when it crashed and its price is unknown. */
    suspend fun saveWithoutVerdict(task: AnalysisTask, status: VacancyStatus, record: LlmRecord?) {
        require(
            status in setOf(VacancyStatus.NOT_A_VACANCY, VacancyStatus.UNSUPPORTED_LANGUAGE, VacancyStatus.FAILED),
        ) {
            "$status is not such a result"
        }
        database.transaction { connection ->
            if (record != null) connection.addToJournal(task.id, record)
            connection.finish(task, status)
        }
    }

    /**
     * Computes every verdict again from the saved facts, without the LLM (FR-14, ADR-012).
     * Returns how many rows were out of date. The other rows are not touched.
     */
    suspend fun recalculate(criteria: Criteria, evaluate: (Facts) -> Analysis): Int =
        database.transaction { connection ->
            val saved =
                connection.query("select vacancy_id, facts from facts") {
                    it.getObject("vacancy_id", UUID::class.java) to it.getString("facts")
                }
            saved.count { (id, text) ->
                val facts = readFacts(id, text) ?: return@count false
                connection.updateVerdict(id, evaluate(facts), criteria)
            }
        }

    /** Null for facts that this version of the server does not understand. One such row must not stop the server. */
    private fun readFacts(id: UUID, text: String): Facts? =
        try {
            json.decodeFromString(text)
        } catch (e: IllegalArgumentException) {
            // The message quotes the vacancy, so it stays out of the log (FR-16).
            log.error("Facts of the vacancy {} cannot be read: {}", id, e.javaClass.name)
            null
        }

    private fun Connection.updateVerdict(id: UUID, analysis: Analysis, criteria: Criteria): Boolean {
        val new =
            arrayOf(
                analysis.verdict.wireName,
                json.encodeToString(analysis.stopFactors),
                json.encodeToString(analysis.questions),
                json.encodeToString(criteria),
            )
        return update(
            """
            update verdicts
            set verdict = ?, stop_factors = ?::jsonb, questions = ?::jsonb, criteria = ?::jsonb, computed_at = now()
            where vacancy_id = ?
              and (verdict, stop_factors, questions, criteria) is distinct from (?, ?::jsonb, ?::jsonb, ?::jsonb)
            """,
            *new,
            id,
            *new,
        ) == 1
    }

    private fun Connection.addToJournal(id: UUID, record: LlmRecord): UUID =
        queryOne(
            """
            insert into llm_runs
                (vacancy_id, model, prompt_version, calls, input_tokens, output_tokens, cost_usd, duration_ms, error)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?)
            returning id
            """,
            id,
            record.model,
            record.promptVersion,
            record.calls,
            record.inputTokens,
            record.outputTokens,
            record.costUsd.toBigDecimal(),
            record.durationMs,
            record.error?.wireName,
        ) { it.getObject("id", UUID::class.java) }!!

    private fun Connection.addToJournal(id: UUID, page: LoadedPage, problem: PageProblem?) =
        update(
            "insert into page_loads (vacancy_id, site, size_bytes, duration_ms, reason) values (?, ?, ?, ?, ?)",
            id,
            page.site,
            page.sizeBytes,
            page.durationMs,
            problem?.wireName,
        )

    /** Returns false when the result is out of date: the text was replaced or somebody has finished the same task. */
    private fun Connection.finish(task: AnalysisTask, status: VacancyStatus, reason: PageProblem? = null): Boolean =
        update(
            """
            update vacancies set status = ?, reason = ?, analyzed_at = now()
            where id = ? and revision = ? and status = 'processing'
            """,
            status.wireName,
            reason?.wireName,
            task.id,
            task.revision,
        ) == 1

    private fun readTask(row: ResultSet) = AnalysisTask(row.getObject("id", UUID::class.java), row.getInt("revision"))

    private fun readVacancy(row: ResultSet) =
        StoredVacancy(
            id = row.getObject("id", UUID::class.java),
            text = row.getString("text"),
            sourceUrl = row.getString("source_url"),
            status = readEnum(row.getString("status")),
            reason = row.getString("reason")?.let { readEnum<PageProblem>(it) },
            analyzedAt = row.getObject("analyzed_at", OffsetDateTime::class.java)?.toInstant()?.toKotlinInstant(),
            title = row.getString("title"),
            company = row.getString("company"),
            facts = row.getString("facts")?.let { json.decodeFromString<Facts>(it) },
            analysis =
                row.getString("verdict")?.let { verdict ->
                    Analysis(
                        verdict = readEnum(verdict),
                        stopFactors = json.decodeFromString(row.getString("stop_factors")),
                        questions = json.decodeFromString(row.getString("questions")),
                    )
                },
        )

    private companion object {
        val log: Logger = LoggerFactory.getLogger(VacancyStore::class.java)

        /** The average price of one analysis (NFR-2). Stands for a price that is not known yet. */
        val EXPECTED_COST_USD = BigDecimal("0.02")

        /** Defaults are written too: a query by hand then sees `not_stated` instead of nothing. */
        val json =
            Json {
                encodeDefaults = true
                ignoreUnknownKeys = true
            }

        /** The opposite of [wireName]. */
        inline fun <reified T : Enum<T>> readEnum(name: String): T = json.decodeFromJsonElement(JsonPrimitive(name))
    }
}

private fun Connection.prepare(sql: String, parameters: Array<out Any?>): PreparedStatement =
    prepareStatement(sql.trimIndent()).apply {
        parameters.forEachIndexed { index, value -> setObject(index + 1, value) }
    }

private fun Connection.update(sql: String, vararg parameters: Any?): Int =
    prepare(sql, parameters).use { it.executeUpdate() }

private fun <T> Connection.query(sql: String, vararg parameters: Any?, read: (ResultSet) -> T): List<T> =
    prepare(sql, parameters).use { statement ->
        statement.executeQuery().use { rows -> buildList { while (rows.next()) add(read(rows)) } }
    }

private fun <T> Connection.queryOne(sql: String, vararg parameters: Any?, read: (ResultSet) -> T): T? =
    query(sql, *parameters, read = read).firstOrNull()

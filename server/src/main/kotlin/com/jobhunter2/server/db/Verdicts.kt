package com.jobhunter2.server.db

import com.jobhunter2.analysis.Analysis
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.wireName
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.util.UUID

/** Facts and criteria in, verdict out. In production it is `evaluate` from `:rules`. */
typealias Rules = (Facts, Criteria) -> Analysis

private val log = LoggerFactory.getLogger("com.jobhunter2.server.db.Verdicts")

/** [outOfDate] counts every changed row, [changed] only the rows with another verdict. */
internal data class Recalculation(
    val outOfDate: Int,
    val changed: Int,
)

/** Lock the profile before it. Null when the person has not filled the criteria in yet. */
internal fun Connection.readCriteria(account: UUID): Criteria? =
    queryOne("select criteria from profile where account_id = ?", account) { it.getString("criteria") }
        ?.let { dbJson.decodeFromString(it) }

/**
 * Computes every verdict of the person again from the saved facts, without the LLM (FR-14, ADR-012).
 * The locked facts cannot be deleted before the end: a verdict needs them.
 */
internal fun Connection.recalculate(account: UUID, criteria: Criteria, rules: Rules): Recalculation {
    val saved =
        query(
            """
            select f.vacancy_id, f.facts, r.verdict
            from facts f
            join vacancies v on v.id = f.vacancy_id
            left join verdicts r on r.vacancy_id = f.vacancy_id
            where v.account_id = ?
            order by f.vacancy_id
            for key share of f
            """,
            account,
        ) { Triple(it.getUuid("vacancy_id"), it.getString("facts"), it.getString("verdict")) }
    var outOfDate = 0
    var changed = 0
    for ((id, text, oldVerdict) in saved) {
        val analysis = rules(readFacts(id, text) ?: continue, criteria)
        if (saveVerdict(id, analysis, criteria)) outOfDate++
        if (analysis.verdict.wireName != oldVerdict) changed++
    }
    return Recalculation(outOfDate, changed)
}

/** Null for facts that this version of the server does not understand. One such row must not stop the others. */
private fun readFacts(id: UUID, text: String): Facts? =
    try {
        dbJson.decodeFromString(text)
    } catch (e: IllegalArgumentException) {
        // The message quotes the vacancy, so it stays out of the log (FR-16).
        log.error("Facts of the vacancy {} cannot be read: {}", id, e.javaClass.name)
        null
    }

/** Returns false when the same verdict is there already. */
internal fun Connection.saveVerdict(id: UUID, analysis: Analysis, criteria: Criteria): Boolean =
    update(
        """
        insert into verdicts (vacancy_id, verdict, stop_factors, questions, criteria)
        values (?, ?, ?::jsonb, ?::jsonb, ?::jsonb)
        on conflict (vacancy_id) do update
        set verdict = excluded.verdict, stop_factors = excluded.stop_factors, questions = excluded.questions,
            criteria = excluded.criteria, computed_at = now()
        where (verdicts.verdict, verdicts.stop_factors, verdicts.questions, verdicts.criteria)
            is distinct from (excluded.verdict, excluded.stop_factors, excluded.questions, excluded.criteria)
        """,
        id,
        analysis.verdict.wireName,
        dbJson.encodeToString(analysis.stopFactors),
        dbJson.encodeToString(analysis.questions),
        dbJson.encodeToString(criteria),
    ) == 1

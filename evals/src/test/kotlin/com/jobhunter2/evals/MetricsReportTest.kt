package com.jobhunter2.evals

import com.jobhunter2.analysis.ChoiceFact
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.DecisionCount
import com.jobhunter2.api.Metrics
import com.jobhunter2.api.PeriodMetrics
import com.jobhunter2.api.StatusCount
import com.jobhunter2.api.WorkMetrics
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.PROMPT_VERSION
import com.jobhunter2.extraction.SERVER_MODEL
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** Test names start with the acceptance criterion from `docs/specs/007-metrics-report.md`. */
class MetricsReportTest {
    private val monday = Instant.parse("2026-11-02T00:00:00Z")
    private val good = WorkMetrics(10, 0.2, 0.02, 0.06, 5_000, 30_000, mapOf("timeout" to 1))
    private val goodMatch = WorkMetrics(4, 0.16, 0.04, 0.12, 20_000, 45_000)

    /** Exactly at the limits is still fine. */
    @Test
    fun `AC-7 everything is within the limits`() {
        val report = report()

        assertEquals("Все пределы соблюдены", report.headline)
        assertEquals(12, report.limits.size)
        assertEquals(setOf(LimitState.KEPT), report.limits.map { it.state }.toSet())
    }

    @Test
    fun `AC-7 a broken limit is the first one`() {
        val report = report(facts = good.copy(averageUsd = 0.03))

        assertEquals("Нарушено: 1", report.headline)
        assertEquals(
            Limit("Разбор: средняя цена", "$0.0300", "не больше $0.0200", "001, NFR", LimitState.BROKEN),
            report.limits.first(),
        )
        val html = report.toHtml(ZoneOffset.UTC)
        assertContains(html, "<h1>Нарушено: 1</h1>")
        assertEquals(1, Regex("✕ Нарушен").findAll(html).count())
    }

    @Test
    fun `AC-7 every limit of price and time can break`() {
        fun broken(work: WorkMetrics) =
            listOf(report(facts = work), report(match = work)).map { report ->
                report.limits.filter { it.state == LimitState.BROKEN }.map { it.name }
            }

        assertEquals(
            listOf(listOf("Разбор: самый дорогой случай"), listOf("Сравнение с CV: самый дорогой случай")),
            broken(good.copy(maxUsd = 0.13)),
        )
        assertEquals(
            listOf(listOf("Разбор: время 95%"), listOf("Сравнение с CV: время 95%")),
            broken(good.copy(slowMs = 45_100)),
        )
        assertEquals(
            listOf(listOf("Разбор: средняя цена"), listOf("Сравнение с CV: средняя цена")),
            broken(good.copy(averageUsd = 0.041)),
        )
    }

    @Test
    fun `AC-8 a missed stop factor stays broken in an old measurement`() {
        val report = report(measurement = measurement(answer = WorkMode.REMOTE, version = "facts-old"))

        assertEquals(
            listOf("Пропущенные стоп-факторы" to "1", "Верные ответы: формат работы" to "0/1   0%"),
            report.limits.filter { it.state == LimitState.BROKEN }.map { it.name to it.actual },
        )
        assertEquals("Нарушено: 2, не проверено: 3", report.headline)
    }

    @Test
    fun `AC-9 an old measurement keeps no promise`() {
        val report = report(measurement = measurement(version = "facts-old"))

        assertEquals("Нарушений нет, не проверено: 5", report.headline)
        val missed = report.limits.single { it.name == "Пропущенные стоп-факторы" }
        assertEquals("0" to LimitState.OLD_MEASUREMENT, missed.actual to missed.state)
        assertContains(report.toHtml(), "Замер устарел: промпт с тех пор изменился")
    }

    @Test
    fun `AC-9 a measurement without some vacancies is old too`() {
        assertEquals(
            LimitState.OLD_MEASUREMENT,
            report(measurement = measurement(isComplete = false))
                .limits
                .first()
                .state,
        )
    }

    @Test
    fun `AC-10 no private folder and an empty database`() =
        runTest {
            val folder = File(System.getProperty("evals.folder"))
            val nothing = Files.createTempDirectory("no-private").toFile()
            assertNull(readLastMeasurement(File(nothing, "private"), InventedSets(folder).facts))

            val empty = PeriodMetrics(monday, DecisionCount(0, 0))
            val metrics = Metrics(monday, empty, List(12) { empty }, emptyList())
            val report = MetricsReport(metrics, "с сервера", null, readInventedQuality(folder))

            assertEquals("Нарушений нет, не проверено: 11", report.headline)
            assertEquals(11, report.limits.count { it.state == LimitState.NO_DATA && it.actual == null })
            val html = report.toHtml(ZoneOffset.UTC)
            assertContains(html, "<strong>Нет данных</strong>")
            assertContains(html, "Замера на настоящих вакансиях на этом компьютере нет.")
            assertFalse(Regex("[^0-9]0%").containsMatchIn(html.substringAfter("<h2>Продукт")), html)
        }

    @Test
    fun `AC-9 a new prompt without recorded answers`() =
        runTest {
            val folder = Files.createTempDirectory("no-recording").toFile()
            val sets = InventedSets(File(System.getProperty("evals.folder")))

            val invented = readInventedQuality(folder, sets)

            assertFalse(invented.isRecorded)
            assertEquals("Нарушений нет, не проверено: 1", report(invented = invented).headline)
        }

    /** Two measurements of the server's model, a newer one of links and a newer one of another model. */
    @Test
    fun `the last measurement of the server's model`() {
        val private = Files.createTempDirectory("private").toFile()
        File(private, "vacancies").mkdirs()
        File(private, "vacancies/01.txt").writeText("Work from the office")
        File(private, "criteria.json").writeText(json.encodeToString(remoteOnly))
        File(private, "labels.json").writeText(
            """{"01": {"checked": true, "fields": {"work_mode": {"value": "office", "quote": "from the office"}}}}""",
        )
        val runs = File(private, "runs").apply { mkdirs() }

        fun save(name: String, version: String) {
            val facts = Facts(workMode = ChoiceFact(WorkMode.OFFICE, "from the office"))
            val result = RunResult("01", ExpectedKind.VACANCY, facts, null, record(version))
            File(runs, "$name.json").writeText(json.encodeToString(listOf(result)))
        }
        save("2026-11-01-100000-${SERVER_MODEL.id}", "older")
        save("2026-11-02-100000-${SERVER_MODEL.id}", "newer")
        save("2026-11-03-100000-${SERVER_MODEL.id}-links", "links")
        save("2026-11-03-100000-claude-other", "other")

        val measurement = checkNotNull(readLastMeasurement(private, TaskSet(emptyList(), remoteOnly)))

        assertEquals(LocalDateTime.of(2026, 11, 2, 10, 0), measurement.finishedAt)
        assertEquals("newer" to 1, measurement.promptVersion to measurement.vacancies)
        assertEquals(emptyList(), measurement.score.missedStops)
    }

    @Test
    fun `the page shows every number with its count`() {
        val html = report().toHtml(ZoneOffset.UTC)

        assertContains(html, "<strong>50% (2 из 4)</strong>")
        assertContains(html, "Откликнулся при «Есть стоп-фактор»: 3. Пропустил при «Стоп-факторов нет»: 2.")
        // One of ten analyses has failed.
        assertContains(html, "<td class=\"number\">10% (1 из 10)</td>")
        assertContains(html, "Виды сбоев: timeout 1.")
        assertContains(html, "<td>17 авг.</td>")
        assertContains(html, "<td>2 нояб.</td>")
    }

    /** NFR-1: the page is private, so it asks nobody for a font or a script. */
    @Test
    fun `the page loads nothing`() {
        val html = report().toHtml()

        assertFalse(Regex("https?:|<script|<link|<img|url\\(|@import").containsMatchIn(html), html)
    }

    private fun report(
        facts: WorkMetrics? = good,
        match: WorkMetrics? = goodMatch,
        measurement: Measurement? = measurement(),
        invented: InventedQuality = InventedQuality(emptyList(), mistakes = 0),
    ): MetricsReport {
        val period = PeriodMetrics(monday, DecisionCount(4, 2), facts, match, WorkMetrics(3, 0.0, 0.0, 0.0, 200, 900))
        val weeks = List(12) { period.copy(from = monday - ((11 - it) * 7).days) }
        val statuses =
            listOf(
                StatusCount(Verdict.STOP, ApplicationStatus.APPLIED, 2),
                StatusCount(Verdict.STOP, ApplicationStatus.REJECTED, 1),
                StatusCount(Verdict.STOP, ApplicationStatus.SKIPPED, 5),
                StatusCount(Verdict.FIT, ApplicationStatus.SKIPPED, 2),
                StatusCount(null, ApplicationStatus.DECIDING, 1),
            )
        return MetricsReport(Metrics(monday, period, weeks, statuses), "с сервера", measurement, invented)
    }

    private val remoteOnly =
        Criteria(
            workModes = setOf(WorkMode.REMOTE),
            contracts = setOf(ContractType.B2B),
            polish = LanguageSkill.C1_PLUS,
            english = LanguageSkill.C1_PLUS,
        )

    /** One vacancy in the office. The owner wants to work from home, so the right verdict is "stop". */
    private fun measurement(
        answer: WorkMode = WorkMode.OFFICE,
        version: String = PROMPT_VERSION,
        isComplete: Boolean = true,
    ): Measurement {
        fun facts(mode: WorkMode) = Facts(workMode = ChoiceFact(mode, "quote"))
        val tasks =
            listOf("01", "02").take(if (isComplete) 1 else 2).map {
                Task(it, "text", ExpectedKind.VACANCY, facts(WorkMode.OFFICE))
            }
        val result = RunResult("01", ExpectedKind.VACANCY, facts(answer), null, record(version))
        return Measurement(
            LocalDateTime.of(2026, 11, 1, 10, 0),
            SERVER_MODEL.id,
            version,
            Score(TaskSet(tasks, remoteOnly), listOf(result)),
            vacancies = 1,
        )
    }

    private fun record(version: String) =
        LlmRecord(
            SERVER_MODEL.id,
            version,
            calls = 1,
            inputTokens = 1,
            outputTokens = 1,
            costUsd = 0.01,
            durationMs = 1,
        )
}

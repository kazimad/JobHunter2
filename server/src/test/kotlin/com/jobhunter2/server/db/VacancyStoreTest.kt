package com.jobhunter2.server.db

import com.jobhunter2.analysis.Analysis
import com.jobhunter2.analysis.ChoiceFact
import com.jobhunter2.analysis.ContractFact
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.StopFactor
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.PageProblem
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.pages.LoadedPage
import com.jobhunter2.server.logsOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.sql.SQLException
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Test names start with the acceptance criterion from `docs/specs/001-vacancy-analysis.md`. */
class VacancyStoreTest {
    private val database = TestDatabase.database

    /** What the rules say now. The real rules have their own tests in `:rules`. */
    private var verdict: Analysis
    private val store = VacancyStore(database, DailyLimits(BigDecimal("1000000"))) { _, _ -> verdict }

    private val criteria =
        Criteria(setOf(WorkMode.REMOTE), setOf(ContractType.B2B), LanguageSkill.UP_TO_B1, LanguageSkill.C1_PLUS, 40.0)
    private val facts =
        Facts(
            workMode = ChoiceFact(WorkMode.HYBRID, "2 dni w biurze, „Kraków”"),
            contract = ContractFact(setOf(ContractType.B2B, ContractType.EMPLOYMENT), "B2B or UoP", unverified = true),
        )
    private val stop =
        Analysis(
            Verdict.STOP,
            listOf(StopFactor(Field.WORK_MODE, listOf("remote"))),
            listOf(Field.CONTRACT, Field.REGION),
        )
    private val record = LlmRecord("model-1", "facts-1", 2, 5_000, 700, 0.013642, 4_100)

    init {
        verdict = stop
    }

    @BeforeTest
    fun saveCriteria() = runBlocking { TestDatabase.setProfile(criteria) }

    @Test
    fun newVacancyIsProcessing() =
        runTest {
            val saved = assertNotNull(store.find(store.create("Zażółć 🚲 text").id))
            assertEquals("Zażółć 🚲 text", saved.text)
            assertEquals(VacancyStatus.PROCESSING, saved.status)
            assertNull(saved.facts)
            assertNull(saved.analysis)
        }

    @Test
    fun unknownVacancyIsNull() = runTest { assertNull(store.find(UUID.randomUUID())) }

    @Test
    fun factsAndVerdictComeBackUnchanged() =
        runTest {
            val task = store.create("text")
            val id = task.id
            store.saveDone(task, Extraction.Done(facts, record))
            val saved = assertNotNull(store.find(id))
            assertEquals(VacancyStatus.DONE, saved.status)
            assertEquals(facts, saved.facts)
            assertEquals(stop, saved.analysis)
            assertEquals(listOf("model-1 facts-1 2 5000 700 0.013642 4100 null"), journal(id))
        }

    /** Spec 003, FR-1 and ADR-014. */
    @Test
    fun titleAndCompanyLiveWithTheFacts() =
        runTest {
            val task = store.create("text")
            store.saveDone(task, Extraction.Done(facts, record, "Developer 🚲", null))
            assertEquals("Developer 🚲" to null, store.find(task.id)?.let { it.title to it.company })

            val next = again(task)
            assertEquals(null to null, store.find(task.id)?.let { it.title to it.company })
            store.saveDone(next, Extraction.Done(facts, record, null, "Fernlake Studio"))
            assertEquals(null to "Fernlake Studio", store.find(task.id)?.let { it.title to it.company })
        }

    @Test
    fun ac32_repeatedAnalysisReplacesTheResult() =
        runTest {
            val task = store.create("text")
            val id = task.id
            store.saveDone(task, Extraction.Done(facts, record))
            val fit = Analysis(Verdict.FIT, emptyList(), emptyList())
            verdict = fit
            store.saveDone(again(task), Extraction.Done(Facts(), record.copy(calls = 1)))

            val saved = assertNotNull(store.find(id))
            assertEquals(Facts(), saved.facts)
            assertEquals(fit, saved.analysis)
            assertEquals(2, journal(id).size)
        }

    @Test
    fun newAnalysisRemovesOldFacts() =
        runTest {
            val task = store.create("text")
            val id = task.id
            store.saveDone(task, Extraction.Done(facts, record))
            store.saveWithoutVerdict(again(task), VacancyStatus.FAILED, record.copy(error = FailureReason.TIMEOUT))

            val saved = assertNotNull(store.find(id))
            assertEquals(VacancyStatus.FAILED, saved.status)
            assertNull(saved.facts)
            assertNull(saved.analysis)
            assertEquals(2, journal(id).size)
        }

    /** The lists of allowed values are in the migration and in Kotlin. This test keeps them equal. */
    @Test
    fun databaseAcceptsEveryValueOfTheEnums() =
        runTest {
            var task = store.create("text")
            val id = task.id
            val withoutVerdict =
                VacancyStatus.entries - VacancyStatus.DONE - VacancyStatus.PROCESSING - VacancyStatus.PAGE_UNAVAILABLE
            for (status in withoutVerdict) {
                store.saveWithoutVerdict(task, status, record)
                assertEquals(status, store.find(id)?.status)
                task = again(task)
            }
            for (problem in PageProblem.entries) {
                store.savePageProblem(task, LoadedPage(null, problem, "jobs.example.com", 1, 1), problem)
                val saved = store.find(id)
                assertEquals(VacancyStatus.PAGE_UNAVAILABLE to problem, saved?.status to saved?.reason)
                task = again(task)
            }
            for (reason in FailureReason.entries) {
                store.saveWithoutVerdict(task, VacancyStatus.FAILED, record.copy(error = reason))
                task = again(task)
            }
            for (verdict in Verdict.entries) {
                this@VacancyStoreTest.verdict = stop.copy(verdict = verdict)
                store.saveDone(task, Extraction.Done(facts, record))
                assertEquals(verdict, store.find(id)?.analysis?.verdict)
                task = again(task)
            }
        }

    @Test
    fun failedSaveLeavesNothing() =
        runTest {
            val task = store.create("text")
            val id = task.id
            assertFailsWith<SQLException> {
                store.saveDone(task, Extraction.Done(facts, record.copy(durationMs = -1)))
            }
            // The facts are written, then the verdict breaks: quotes cannot hold the zero character.
            verdict = stop.copy(stopFactors = listOf(StopFactor(Field.RATE, listOf("\u0000"))))
            assertFailsWith<SQLException> { store.saveDone(task, Extraction.Done(facts, record)) }

            assertEquals(VacancyStatus.PROCESSING, store.find(id)?.status)
            assertNull(store.find(id)?.facts)
            assertEquals(emptyList(), journal(id))
        }

    @Test
    fun deletedVacancyKeepsOnlyThePriceInTheJournal() =
        runTest {
            val task = store.create("text")
            val id = task.id
            store.saveDone(task, Extraction.Done(facts, record.copy(model = "deleted-$id")))
            execute("delete from vacancies where id = '$id'")

            assertNull(store.find(id))
            assertEquals("0", ask("select count(*) from facts where vacancy_id = '$id'"))
            assertEquals("0", ask("select count(*) from verdicts where vacancy_id = '$id'"))
            assertEquals(
                "0.013642",
                ask("select cost_usd from llm_runs where model = 'deleted-$id' and vacancy_id is null"),
            )
        }

    @Test
    fun ac33_databaseErrorDoesNotShowTheVacancy() =
        runTest {
            val secret = "a-piece-of-a-vacancy"
            val error =
                assertFailsWith<SQLException> {
                    database.transaction { connection ->
                        connection
                            .prepareStatement(
                                "insert into vacancies (account_id, text, status) values (?, ?, 'wrong')",
                            ).use {
                                it.setObject(1, TestDatabase.account)
                                it.setString(2, secret)
                                it.executeUpdate()
                            }
                    }
                }
            assertContains(error.message.orEmpty(), "vacancies_status_check")
            assertFalse(secret in error.toString(), error.toString())
            assertContains(TestDatabase.logs, "vacancies_status_check")
            assertFalse(secret in TestDatabase.logs)
        }

    @Test
    fun secondStartAppliesNothing() =
        runTest {
            val task = store.create("text")
            val id = task.id
            val applied = ask("select count(*) from flyway_schema_history")
            database.migrate()
            assertNotNull(store.find(id))
            assertEquals(applied, ask("select count(*) from flyway_schema_history"))
        }

    @Test
    fun closedDatabaseIsNotReady() =
        runTest {
            val other = Database(TestDatabase.config)
            assertEquals(true, other.isReady())
            other.close()
            assertEquals(false, other.isReady())
        }

    /** ADR-011: one task is finished only once, and a result for an old text is not shown. */
    @Test
    fun outdatedResultGetsOnlyAJournalRow() =
        runTest {
            val old = store.create("text")
            val new = assertNotNull(store.replaceText(old.id, "new text"))
            assertNull(store.begin(old))
            assertEquals("new text", store.begin(new)?.text)

            store.saveDone(old, Extraction.Done(facts, record))
            assertEquals(VacancyStatus.PROCESSING, store.find(old.id)?.status)
            store.saveWithoutVerdict(new, VacancyStatus.NOT_A_VACANCY, record)
            store.saveDone(new, Extraction.Done(facts, record))
            assertEquals(VacancyStatus.NOT_A_VACANCY, store.find(old.id)?.status)
            assertNull(store.find(old.id)?.facts)
            assertEquals(3, journal(old.id).size)
        }

    @Test
    fun onlyUnfinishedVacanciesWaitForAnalysis() =
        runTest {
            val waiting = store.create("text")
            val done = store.create("text")
            store.saveDone(done, Extraction.Done(facts, record))
            assertContains(store.unfinished(), waiting)
            assertFalse(done in store.unfinished())
        }

    @Test
    fun ac37_newRulesChangeTheVerdictOnceAndKeepTheFacts() =
        runTest {
            val id = store.create("text").also { store.saveDone(it, Extraction.Done(facts, record)) }.id
            val before = assertNotNull(store.find(id))
            val fit = Analysis(Verdict.FIT, emptyList(), listOf(Field.RATE))

            verdict = fit
            assertTrue(store.recalculate() > 0)
            assertEquals(before.copy(analysis = fit), store.find(id))
            assertEquals(0, store.recalculate())
            assertEquals(1, journal(id).size)
        }

    /** The verdict is the same, but the row must show the criteria that gave it. */
    @Test
    fun newCriteriaAreSavedNextToTheSameVerdict() =
        runTest {
            val id = store.create("text").also { store.saveDone(it, Extraction.Done(facts, record)) }.id
            TestDatabase.setProfile(criteria.copy(maxHoursPerWeek = 20.0))
            store.recalculate()
            assertEquals("20.0", ask("select criteria ->> 'max_hours_per_week' from verdicts where vacancy_id = '$id'"))
        }

    @Test
    fun unreadableFactsDoNotStopTheOthers() {
        val logs =
            logsOf {
                runTest {
                    val broken =
                        store
                            .create(
                                "text",
                            ).also { store.saveDone(it, Extraction.Done(facts, record)) }
                            .id
                    val good =
                        store
                            .create(
                                "text",
                            ).also { store.saveDone(it, Extraction.Done(facts, record)) }
                            .id
                    val json = """{"work_mode":{"value":"on_the_moon","quote":"a-piece-of-a-vacancy"}}"""
                    execute("update facts set facts = '$json' where vacancy_id = '$broken'")

                    val fit = Analysis(Verdict.FIT, emptyList(), emptyList())
                    verdict = fit
                    store.recalculate()
                    assertEquals(fit, store.find(good)?.analysis)
                    execute("delete from vacancies where id = '$broken'")
                }
            }
        assertContains(logs, "cannot be read")
        assertFalse("a-piece-of-a-vacancy" in logs, logs)
    }

    /** The next analysis of the same text. */
    private suspend fun again(task: AnalysisTask) = assertNotNull(store.replaceText(task.id, "text"))

    private suspend fun journal(id: UUID): List<String> =
        database.transaction { connection ->
            val columns = "model, prompt_version, calls, input_tokens, output_tokens, cost_usd, duration_ms, error"
            connection
                .createStatement()
                .executeQuery(
                    "select $columns from llm_runs where vacancy_id = '$id' order by id",
                ).use {
                    buildList {
                        while (it.next()) {
                            add(
                                (1..8).joinToString(" ") { column -> "${it.getString(column)}" },
                            )
                        }
                    }
                }
        }

    private suspend fun ask(sql: String): String? =
        database.transaction { connection ->
            connection.createStatement().executeQuery(sql).use { if (it.next()) it.getString(1) else null }
        }

    private suspend fun execute(sql: String) =
        database.transaction { connection -> connection.createStatement().use { it.executeUpdate(sql) } }
}

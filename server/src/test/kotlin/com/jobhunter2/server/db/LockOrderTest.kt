package com.jobhunter2.server.db

import com.jobhunter2.analysis.ChoiceFact
import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.analysis.Requirement
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.Change
import com.jobhunter2.extraction.Extraction
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.extraction.Matching
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Two transactions that take the same rows in another order stop each other, and PostgreSQL breaks one of them. */
class LockOrderTest {
    private val database = TestDatabase.database
    private val record = LlmRecord("model-1", "v1", 1, 1, 1, 0.01, 1)
    private val criteria =
        Criteria(setOf(WorkMode.REMOTE), setOf(ContractType.B2B), LanguageSkill.UP_TO_B1, LanguageSkill.C1_PLUS)

    @Test
    fun newProfileWaitsForAVacancyThatIsBeingDeleted() =
        runBlocking {
            TestDatabase.clean()
            TestDatabase.setProfile(criteria, "Kotlin")
            val limit = DailyLimits(BigDecimal("1000000"))
            val vacancies = VacancyStore(database, limit)
            val matches = MatchStore(database, limit)
            val analysis = vacancies.create("text")
            val facts = Facts(workMode = ChoiceFact(WorkMode.REMOTE, "remote"))
            val match = assertNotNull(vacancies.saveDone(analysis, Extraction.Done(facts, record)))
            val requirements = listOf(Requirement(Importance.MUST, MatchAnswer.HAVE, "text", "Kotlin"))
            matches.saveDone(match, "Kotlin", Matching.Done(requirements, record))

            // A deletion takes the facts first and the comparison after them. Here is time between the two.
            val hasFacts = CompletableDeferred<Unit>()
            val deletion =
                async(Dispatchers.IO) {
                    database.transaction { connection ->
                        connection.query("select 1 from facts for update") { }
                        hasFacts.complete(Unit)
                        val waiting = "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"
                        while (connection.queryOne(waiting) { it.getInt(1) } == 0) Thread.sleep(5)
                        connection.update("delete from facts")
                    }
                }
            hasFacts.await()
            ProfileStore(
                database,
            ).save(TestDatabase.account, criteria.copy(needsParallelWork = true), Change.To("Java"))

            deletion.await()
            assertEquals("Java", ProfileStore(database).find(TestDatabase.account)?.cv)
            assertNull(vacancies.find(analysis.id)?.facts)
        }

    /** The cleaning of sessions does not wait for a deletion of an account, so it cannot stop one. */
    @Test(timeout = 20_000)
    fun endedSessionsAreSkippedWhileAnotherTransactionHasThem() {
        val accounts = AccountStore(database)
        runBlocking {
            TestDatabase.clean()
            accounts.signIn("google-1")
            accounts.signIn("google-2")
            database.transaction { it.update("update sessions set last_used_at = now() - interval '91 days'") }
            database.transaction { connection ->
                connection.query("select 1 from sessions limit 1 for update") { }
                assertEquals(1, runBlocking { accounts.deleteEndedSessions() })
            }
            assertEquals(1, accounts.deleteEndedSessions())
        }
    }
}

package com.jobhunter2.server.db

import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.extraction.LlmRecord
import com.jobhunter2.pages.LoadedPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

/** Test names start with the acceptance criterion from `docs/specs/005-sign-in-and-limits.md`. */
class AccountStoreTest {
    private val accounts = AccountStore(TestDatabase.database)
    private val vacancies = VacancyStore(TestDatabase.database, DailyLimits(BigDecimal("1000000")))
    private val record = LlmRecord("model-1", "facts-1", 1, 1, 1, 0.01, 1)

    @BeforeTest
    fun clean() = runBlocking { TestDatabase.clean() }

    @Test
    fun ac30_onlyOnePersonGetsTheOldDataWhenManySignInAtOnce() =
        runBlocking {
            val old = accounts.createWithoutPerson()
            val people =
                List(12) { async(Dispatchers.IO) { "google-${it % 3}" to accounts.signIn("google-${it % 3}").account } }
                    .awaitAll()
                    .distinct()
            assertEquals(3, people.size, "$people")
            assertEquals(1, people.count { it.second == old })
            assertEquals(3, accounts.all().size)
        }

    /** Two transactions that take the same rows in another order stop each other, and PostgreSQL breaks one of them. */
    @Test
    fun ac25_deletionWaitsForTheWorkThatRuns() =
        runBlocking {
            val page = LoadedPage("text", null, "jobs.example.com", 1, 1)
            repeat(15) { round ->
                val session = accounts.signIn("google-$round")
                val tasks = List(8) { vacancies.create(session.account, "text $it") }
                for (task in tasks) {
                    launch(Dispatchers.IO) { vacancies.savePageText(task, page, "text") }
                    launch(Dispatchers.IO) { vacancies.saveWithoutVerdict(task, VacancyStatus.FAILED, record) }
                }
                accounts.delete(session.account, session.key)
            }
            // The price is never lost.
            coroutineContext.job.children.forEach { it.join() }
            val rows =
                TestDatabase.database.transaction { connection ->
                    connection.queryOne(
                        """
                        select (select count(*) from llm_runs where account_id is null) as prices,
                               (select count(*) from vacancies) + (select count(*) from page_loads) as others
                        """,
                    ) { it.getInt("prices") to it.getInt("others") }
                }
            assertEquals(15 * 8 to 0, rows)
        }

    /** NFR-3. */
    @Test
    fun checkOfASessionTakesLessThanTenMilliseconds() =
        runBlocking {
            val key = accounts.signIn("google-1").key
            val times = List(300) { measureTime { accounts.find(key) } }.sorted()
            assertTrue(times[times.size * 95 / 100] < 10.milliseconds, "${times[times.size * 95 / 100]}")
        }
}

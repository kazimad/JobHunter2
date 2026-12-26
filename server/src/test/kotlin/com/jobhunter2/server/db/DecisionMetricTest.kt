package com.jobhunter2.server.db

import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaInstant

/** Test names start with the acceptance criterion from `docs/specs/003-analysis-and-applications.md`. */
class DecisionMetricTest {
    private val database = TestDatabase.database
    private val applications = ApplicationStore(database)
    private val now = Clock.System.now()

    @BeforeTest
    fun clean() =
        runTest {
            TestDatabase.clean()
            TestDatabase.setProfile(criteria = null)
        }

    @Test
    fun ac37_halfOfTheVacanciesGotADecisionInADay() =
        runTest {
            for (time in listOf(1.hours, 23.hours, 25.hours)) decide(vacancy(age = 3.days), after = time)
            vacancy(age = 3.days)
            decide(vacancy(age = 23.hours), after = 1.hours)
            assertEquals(Metric(vacancies = 4, decided = 2, percent = 50), metric())
        }

    /** Exactly a day is still a day. */
    @Test
    fun ac37_theBorder() =
        runTest {
            decide(vacancy(age = 3.days), after = 24.hours)
            decide(vacancy(age = 3.days), after = 24.hours + 1.minutes)
            vacancy(age = 24.hours)
            assertEquals(Metric(vacancies = 3, decided = 1, percent = 33), metric())
        }

    @Test
    fun ac68_aReturnKeepsTheDecisionAndOnlyReadyAnalysesCount() =
        runTest {
            val returned = vacancy(age = 3.days)
            decide(returned, after = 1.hours)
            decide(returned, after = 2.hours, ApplicationStatus.DECIDING)
            decide(returned, after = 30.hours)
            for (status in listOf(
                "failed",
                "page_unavailable",
                "not_a_vacancy",
                "unsupported_language",
                "processing",
            )) {
                decide(vacancy(age = 3.days, status), after = 1.hours)
            }
            val deleted = vacancy(age = 3.days)
            decide(deleted, after = 1.hours)
            applications.delete(TestDatabase.account, deleted)
            assertEquals(Metric(vacancies = 1, decided = 1, percent = 100), metric())
        }

    @Test
    fun ac69_withoutOldVacanciesThereIsNoPercent() =
        runTest {
            vacancy(age = 1.hours)
            assertEquals(Metric(vacancies = 0, decided = 0, percent = null), metric())
        }

    private data class Metric(
        val vacancies: Int,
        val decided: Int,
        val percent: Int?,
    )

    private suspend fun metric() =
        database.transaction { connection ->
            connection.queryOne("select * from decision_in_a_day") { row ->
                Metric(row.getInt("vacancies"), row.getInt("decided"), row.getBigDecimal("percent")?.toInt())
            }
        }

    private suspend fun vacancy(age: Duration, status: String = "done"): UUID {
        val id = UUID.randomUUID()
        val createdAt = (now - age).toJavaInstant().toString()
        // The reason is there only for a page.
        val reason = if (status == "page_unavailable") "site_error" else null
        database.transaction { connection ->
            connection.update(
                """
                insert into vacancies (id, account_id, text, status, reason, created_at, application_status_changed_at)
                values (?, ?, 'text', ?, ?, ?::timestamptz, ?::timestamptz)
                """,
                id,
                TestDatabase.account,
                status,
                reason,
                createdAt,
                createdAt,
            )
        }
        return id
    }

    /** The phone sends the time of the tap. */
    private suspend fun decide(id: UUID, after: Duration, status: ApplicationStatus = ApplicationStatus.APPLIED) {
        val createdAt =
            applications
                .all(TestDatabase.account)
                .single { it.id == id.toString() }
                .vacancy.createdAt
        applications.change(TestDatabase.account, id, ApplicationPatch(status = status, changedAt = createdAt + after))
    }
}

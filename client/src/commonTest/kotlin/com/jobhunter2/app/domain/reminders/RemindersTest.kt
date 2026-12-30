package com.jobhunter2.app.domain.reminders

import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.Change
import com.jobhunter2.app.FakeApplicationDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.data.storage.RoomReminderStore
import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.json
import com.jobhunter2.app.list
import com.jobhunter2.app.repository
import com.jobhunter2.app.row
import com.jobhunter2.app.setTimeZone
import com.jobhunter2.app.time
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant

/** Spec 003, FR-20…FR-22. The phone is in Warsaw, in winter it is one hour ahead of UTC. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemindersTest {
    private val dao = FakeApplicationDao()
    private val clock = PhoneClock(time("2026-12-26T14:00:00Z"))
    private val notice = FakeNotice()

    /** The nearest reminder of every plan. */
    private val planned = mutableListOf<Instant?>()
    private var plan = emptyList<StepDay>()

    @BeforeTest
    fun warsaw() = setTimeZone("Europe/Warsaw")

    @AfterTest
    fun back() = setTimeZone(null)

    @Test
    fun `ac28 the reminder comes on its day and not before nine`() =
        test(row("a", step = "2026-12-27")) { reminders, _ ->
            assertEquals(time("2026-12-27T08:00:00Z"), planned.last())
            clock.now = time("2026-12-27T07:59:00Z")
            reminders.remind()
            assertEquals(emptyList(), notice.shown)
            assertEquals(time("2026-12-27T08:00:00Z"), planned.last())
            clock.now = time("2026-12-27T08:00:00Z")
            reminders.remind()
            assertEquals(listOf(listOf("a")), notice.shown)
            assertNull(planned.last())
        }

    @Test
    fun `ac29 one notification for a day and the next day has its own`() =
        test(
            row("a", step = "2026-12-27"),
            row("b", step = "2026-12-28"),
            row("c", step = "2026-12-27"),
            row("d", ApplicationStatus.INTERVIEW, step = "2026-12-27"),
            row("e"),
        ) { reminders, _ ->
            clock.now = time("2026-12-27T08:10:00Z")
            reminders.remind()
            assertEquals(listOf(setOf("a", "c", "d")), notice.shown.map { it.toSet() })
            assertEquals(time("2026-12-28T08:00:00Z"), planned.last())
        }

    @Test
    fun `the plan has every day with its steps and the nearest one is the first`() =
        test(
            row("late", step = "2027-01-03"),
            row("b", step = "2026-12-28"),
            row("a", step = "2026-12-27"),
            row("c", step = "2026-12-27"),
            row("today", step = "2026-12-26"),
            row("none"),
        ) { _, applications ->
            assertEquals(
                listOf(
                    time("2026-12-27T08:00:00Z") to setOf("a", "c"),
                    time("2026-12-28T08:00:00Z") to setOf("b"),
                    time("2027-01-03T08:00:00Z") to setOf("late"),
                ),
                plan.map { day -> day.time to day.steps.map { it.id }.toSet() },
            )
            applications.delete("c")
            assertEquals(listOf("a"), plan.first().steps.map { it.id })
        }

    @Test
    fun `ac30 a date that was moved or removed or deleted does not remind`() =
        test(
            row("moved", step = "2026-12-27"),
            row("removed", step = "2026-12-27"),
            row("deleted", step = "2026-12-27"),
        ) { reminders, applications ->
            applications.change("moved", step("2027-01-03"))
            applications.change("removed", step(null))
            assertEquals(time("2026-12-27T08:00:00Z"), planned.last())
            applications.delete("deleted")
            assertEquals(time("2027-01-03T08:00:00Z"), planned.last())
            clock.now = time("2026-12-27T08:00:00Z")
            reminders.remind()
            assertEquals(emptyList(), notice.shown)
        }

    @Test
    fun `nothing comes twice even after the server has sent the list again`() =
        test(row("a", step = "2026-12-27")) { reminders, applications ->
            clock.now = time("2026-12-27T08:00:00Z")
            reminders.remind()
            reminders.remind()
            applications.refresh()
            applications.change("a", ApplicationPatch(note = Change.To("Ask about the team")))
            reminders.remind()
            assertEquals(1, notice.shown.size)
            assertNull(planned.last())
        }

    @Test
    fun `ac61 the phone was off for two days`() =
        test(
            row("a", step = "2026-12-27"),
            row("b", step = "2026-12-28"),
            row("c", step = "2026-12-29"),
        ) { reminders, _ ->
            clock.now = time("2026-12-28T20:00:00Z")
            reminders.remind()
            assertEquals(listOf(listOf("a", "b")), notice.shown)
            assertEquals(time("2026-12-29T08:00:00Z"), planned.last())
        }

    @Test
    fun `ac62 nine o'clock is where the phone is`() =
        test(row("a", step = "2026-12-27")) { reminders, _ ->
            setTimeZone("America/New_York")
            reminders.plan()
            assertEquals(time("2026-12-27T14:00:00Z"), planned.last())
            // The system can be late with the news about the new zone.
            clock.now = time("2026-12-27T08:00:00Z")
            reminders.remind()
            assertEquals(emptyList(), notice.shown)
        }

    @Test
    fun `ac63 the notification keeps only what still needs an action`() =
        test(row("a", step = "2026-12-27"), row("b", step = "2026-12-27")) { reminders, applications ->
            clock.now = time("2026-12-27T08:00:00Z")
            reminders.remind()
            assertEquals(listOf("a", "b"), notice.kept)
            applications.change("a", step("2027-01-03"))
            assertEquals(listOf("b"), notice.kept)
            applications.change("b", ApplicationPatch(ApplicationStatus.REJECTED, Change.To(null)))
            assertEquals(emptyList(), notice.kept)
        }

    @Test
    fun `ac64 a date that appears after nine does not remind`() =
        test(
            row("old", step = "2026-12-20"),
            row("today", step = "2026-12-26"),
            row("own"),
        ) { reminders, applications ->
            applications.change("own", step("2026-12-26"))
            reminders.remind()
            assertEquals(emptyList(), notice.shown)
            assertNull(planned.last())
        }

    @Test
    fun `a date for today that appears before nine reminds`() =
        test(row("a", step = "2026-12-26"), row("b")) { reminders, applications ->
            clock.now = time("2026-12-28T07:00:00Z")
            applications.change("b", step("2026-12-28"))
            assertEquals(time("2026-12-28T08:00:00Z"), planned.last())
            // The date goes away and comes back.
            applications.change("b", step(null))
            applications.change("b", step("2026-12-28"))
            clock.now = time("2026-12-28T08:00:00Z")
            reminders.remind()
            assertEquals(listOf(listOf("b")), notice.shown)
        }

    @Test
    fun `a new date after a reminder reminds again`() =
        test(row("a", step = "2026-12-27")) { reminders, applications ->
            clock.now = time("2026-12-27T08:00:00Z")
            reminders.remind()
            applications.change("a", step("2026-12-30"))
            assertEquals(time("2026-12-30T08:00:00Z"), planned.last())
            clock.now = time("2026-12-30T08:00:00Z")
            reminders.remind()
            assertEquals(listOf(listOf("a"), listOf("a")), notice.shown)
        }

    private fun step(date: String?) = ApplicationPatch(nextStepOn = Change.To(date?.let(LocalDate::parse)))

    /** The [rows] come from the server. After that there is no network: reminders must not need it. */
    private fun test(
        vararg rows: ApplicationSummary,
        test: suspend TestScope.(Reminders, ApplicationRepository) -> Unit,
    ) = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val server = FakeServer(dispatcher) { json(list(*rows)) }
        val applications = repository(server, dispatcher, dao, clock = clock)
        val reminders =
            Reminders(
                RoomReminderStore(dao),
                notice,
                { days -> planned += days.firstOrNull()?.time.also { plan = days } },
                clock,
            )
        backgroundScope.launch(dispatcher) { reminders.follow() }
        applications.refresh()
        val answer = server.answer
        server.answer = { if (it.url.encodedPath == "/applications") answer(it) else throw IOException("no network") }
        test(reminders, applications)
    }

    private class PhoneClock(
        var now: Instant,
    ) : Clock {
        override fun now() = now
    }

    private class FakeNotice : StepNotice {
        val shown = mutableListOf<List<String>>()
        var kept = emptyList<String>()

        override fun show(steps: List<ApplicationSummary>) {
            shown += steps.map { it.id }
        }

        override fun keep(steps: List<ApplicationSummary>) {
            kept = steps.map { it.id }
        }
    }
}

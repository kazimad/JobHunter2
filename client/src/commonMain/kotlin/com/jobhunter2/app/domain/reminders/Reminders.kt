package com.jobhunter2.app.domain.reminders

import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.app.domain.applications.SavedApplication
import com.jobhunter2.app.domain.applications.today
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Instant

/** The notification about the steps. There is never more than one. */
interface StepNotice {
    fun show(steps: List<ApplicationSummary>)

    /** Only [steps] still need an action. The notification loses the others, or leaves when nothing is left. */
    fun keep(steps: List<ApplicationSummary>)
}

/** The steps that one reminder is about. */
data class StepDay(
    val time: Instant,
    val steps: List<ApplicationSummary>,
)

fun interface ReminderSchedule {
    /**
     * Everything that waits, the nearest day first. It replaces the last plan. Android asks the system to call [Reminders.remind] on the
     * first day, even if the app is closed. An iPhone cannot do that, so it gives all days to the system at once.
     */
    fun plan(days: List<StepDay>)
}

/** The applications, and which of them the app has reminded of. */
interface ReminderStore {
    fun watchAll(): Flow<List<SavedApplication>>

    suspend fun all(): List<SavedApplication>

    /** The user has seen the reminders of [steps], or could not see them without a permission. */
    suspend fun reminded(steps: List<SavedApplication>)
}

/**
 * Reminds of the next steps (spec 003, FR-20…FR-22). The database knows which reminders have not come yet, so nothing is lost after a
 * restart of the phone, and nothing comes twice.
 */
@Inject
@SingleIn(AppScope::class)
class Reminders(
    private val store: ReminderStore,
    private val notice: StepNotice,
    private val schedule: ReminderSchedule,
    private val clock: Clock = Clock.System,
) {
    /** The last plan must be about the last list. */
    private val mutex = Mutex()

    /** Every change of a date, from the user or from the server, makes a new plan. */
    suspend fun follow() =
        store
            .watchAll()
            .map { rows -> rows.map { Triple(it.id, it.summary.application.nextStepOn, it.remindedOn) }.toSet() }
            .distinctUntilChanged()
            .collect { plan() }

    /** Also for a new time zone: 9:00 is another moment there. */
    suspend fun plan() = mutex.withLock { planNext() }

    /** The system calls it when it finds the time, so it can be too late for some steps, and even too early after a flight. */
    suspend fun remind() =
        // A new plan stops the work that calls this. A notification without its mark in the database would come again.
        withContext(NonCancellable) {
            mutex.withLock {
                val now = clock.now()
                val due = store.all().filter { row -> row.reminderAt.let { it != null && it <= now } }
                if (due.isNotEmpty()) {
                    notice.show(due.map { it.summary })
                    store.reminded(due)
                }
                planNext()
            }
        }

    private suspend fun planNext() {
        val rows = store.all()
        val today = clock.today()
        notice.keep(
            rows.map { it.summary }.filter { row ->
                row.application.nextStepOn.let { it != null && it <= today }
            },
        )
        schedule.plan(
            rows
                .groupBy({ it.reminderAt }, { it.summary })
                .mapNotNull { (time, steps) -> time?.let { StepDay(it, steps) } }
                .sortedBy { it.time },
        )
    }
}

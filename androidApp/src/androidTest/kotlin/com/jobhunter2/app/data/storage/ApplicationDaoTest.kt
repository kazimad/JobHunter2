package com.jobhunter2.app.data.storage

import androidx.room3.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.analysis.Requirement
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.Change
import com.jobhunter2.api.CvMatch
import com.jobhunter2.api.MatchStatus
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancySummary
import com.jobhunter2.app.data.storage.AppDatabase
import com.jobhunter2.app.data.storage.OpenApplicationRow
import com.jobhunter2.app.data.storage.clear
import com.jobhunter2.app.domain.applications.reminderTime
import com.jobhunter2.app.presentation.applications.sections
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.measureTime

/** The queries on the real database of the phone. The rules are tested without it. */
class ApplicationDaoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database = Room.inMemoryDatabaseBuilder<AppDatabase>(context).build()
    private val dao = database.applications()
    private val now = Instant.parse("2026-12-25T10:00:00Z")
    private val tomorrow = LocalDate(2026, 12, 26)
    private val vacancy = Vacancy("a", VacancyStatus.DONE, title = "Żółw \uD83D\uDEB2", verdict = Verdict.STOP)

    @After
    fun close() {
        database.close()
        context.deleteDatabase(FILE)
    }

    @Test
    fun everythingComesBack() =
        runBlocking {
            assertNull(dao.watchRefresh().first())
            dao.replaceAll(listOf(row("a"), row("b")), now)
            assertEquals(now.toEpochMilliseconds(), dao.watchRefresh().first())
            assertEquals(
                setOf(row("a"), row("b")),
                dao
                    .watchAll()
                    .first()
                    .map { it.summary }
                    .toSet(),
            )
            assertEquals(OpenApplicationRow(row("a"), null, null), dao.watch("a").first())
            dao.save(vacancy, now)
            assertEquals(
                vacancy to false,
                dao
                    .watch("a")
                    .first()
                    ?.toApplication()
                    ?.let { it.vacancy to it.isOutdated },
            )
            dao.outdateAll()
            assertEquals(true, dao.watch("a").first()?.isOutdated)
            dao.replaceAll(listOf(row("b")), now)
            assertNull(dao.watch("a").first())
            // The analysis has left with its row.
            dao.replaceAll(listOf(row("a")), now)
            assertNull(
                dao
                    .watch("a")
                    .first()
                    ?.toApplication()
                    ?.vacancy,
            )
        }

    /** Spec 006, AC-39 and AC-46. */
    @Test
    fun aComparisonIsSavedWithoutTheCvAndForgottenWithIt() =
        runBlocking {
            val kotlin = Requirement(Importance.MUST, MatchAnswer.HAVE, "Kotlin", "Kotlin since 2019", "Kotlin, Room")
            val match = CvMatch(MatchStatus.DONE, requirements = listOf(kotlin))
            dao.replaceAll(listOf(row("a"), row("b")), now)
            dao.save(Vacancy("a", VacancyStatus.DONE, cvMatch = match), now)
            dao.save(Vacancy("b", VacancyStatus.DONE, title = "Android Developer"), now)
            assertEquals(
                listOf(kotlin.copy(cvQuote = null)),
                dao
                    .watch("a")
                    .first()
                    ?.toApplication()
                    ?.vacancy
                    ?.cvMatch
                    ?.requirements,
            )
            dao.forgetComparisons()
            assertEquals(
                Vacancy("a", VacancyStatus.DONE),
                dao
                    .watch("a")
                    .first()
                    ?.toApplication()
                    ?.vacancy,
            )
            assertEquals(
                "Android Developer",
                dao
                    .watch("b")
                    .first()
                    ?.toApplication()
                    ?.vacancy
                    ?.title,
            )
        }

    @Test
    fun changesKeepTheirOrderAndTheDifferenceBetweenNullAndNothing() =
        runBlocking {
            dao.replaceAll(listOf(row("a"), row("b")), now)
            val patches =
                listOf(
                    ApplicationPatch(ApplicationStatus.APPLIED, Change.To(LocalDate(2027, 1, 1)), changedAt = now),
                    ApplicationPatch(note = Change.To("Ask about the team")),
                    ApplicationPatch(nextStepOn = Change.To(null)),
                )
            patches.forEach { dao.change("a", it, now) }
            assertEquals(patches, dao.changes().map { it.patch })
            val changed = Application(ApplicationStatus.APPLIED, now, note = "Ask about the team")
            assertEquals(changed, dao.find("a")?.summary?.application)

            dao.finish(dao.changes().first(), Application(ApplicationStatus.APPLIED, now, LocalDate(2027, 1, 1)), now)
            assertEquals(changed, dao.find("a")?.summary?.application)

            dao.deleteLater("a")
            dao.replaceAll(listOf(row("a"), row("b")), now)
            assertEquals(listOf("b"), dao.watchAll().first().map { it.id })
            assertEquals(listOf("a" to null), dao.changes().map { it.applicationId to it.patch })
            dao.forget("a")
            assertEquals(emptyList(), dao.changes())
        }

    /** Spec 005, AC-16: the next person must see nothing, not even the time of the last list. */
    @Test
    fun afterASignOutThereIsNothing() =
        runBlocking {
            dao.replaceAll(listOf(row("a"), row("b")), now)
            dao.save(vacancy, now)
            dao.change("a", ApplicationPatch(note = Change.To("x")), now)
            dao.deleteLater("b")
            assertEquals(2, dao.changes().size)
            database.clear()
            assertEquals(listOf(0, 0, 0), listOf(dao.all(), dao.analyses(), dao.changes()).map { it.size })
            assertNull(dao.watchRefresh().first())
        }

    /** The list must not blink when the server sends it again. */
    @Test
    fun aNewListNeverLooksEmpty() =
        runBlocking {
            dao.replaceAll(listOf(row("0")), now)
            val sizes = mutableListOf<Int>()
            val watcher =
                launch(Dispatchers.IO, CoroutineStart.UNDISPATCHED) {
                    dao
                        .watchAll()
                        .onEach { sizes += it.size }
                        .takeWhile { rows -> rows.none { it.id == "20" } }
                        .collect {}
                }
            for (i in 1..20) dao.replaceAll(List(100) { row("${it + i}") }, now)
            dao.replaceAll(listOf(row("20")), now)
            watcher.join()
            assertTrue(sizes.none { it == 0 }, "$sizes")
        }

    /** AC-46: from a closed database to the sections. */
    @Test
    fun fiveHundredApplicationsOpenWithinASecond() =
        runBlocking {
            val statuses = ApplicationStatus.entries
            val rows = List(500) { row("id$it", statuses[it % statuses.size]) }
            open().apply {
                applications().replaceAll(rows, now)
                close()
            }
            val time =
                measureTime {
                    val database = open()
                    val saved =
                        database
                            .applications()
                            .watchAll()
                            .first()
                            .map { it.toApplication() }
                    assertEquals(500, sections(saved, emptyList(), LocalDate(2026, 12, 25)).sumOf { it.rows.size })
                    database.close()
                }
            assertTrue(time < 1.seconds, "$time")
        }

    /** AC-58: the first version of the database had only the vacancies that are not sent. */
    @Test
    fun anUpdateOfTheAppKeepsTheUnsentVacancies() =
        runBlocking {
            context.openOrCreateDatabase(FILE, 0, null).use {
                it.execSQL(
                    "CREATE TABLE `outgoing` (`key` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `status` TEXT NOT NULL, `request_id` TEXT, " +
                        "`vacancy_id` TEXT, PRIMARY KEY(`key`))",
                )
                it.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                it.execSQL("INSERT INTO room_master_table VALUES(42, '7ffceb89020c90c6653bf0597f06ed4b')")
                it.execSQL("INSERT INTO outgoing VALUES('k', 'text', 5, 'NO_NETWORK', NULL, NULL)")
                it.version = 1
            }
            val database = open()
            assertEquals(listOf("k" to "text"), database.outgoing().unsent().map { it.key to it.text })
            database.applications().replaceAll(listOf(row("a")), now)
            assertEquals(
                1,
                database
                    .applications()
                    .watchAll()
                    .first()
                    .size,
            )
            database.close()
        }

    /** Before the reminders the app had the dates already. They have to remind too. */
    @Test
    fun anUpdateOfTheAppPlansTheOldDates() =
        runBlocking {
            context.openOrCreateDatabase(FILE, 0, null).use {
                it.execSQL(
                    "CREATE TABLE `outgoing` (`key` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `status` TEXT NOT NULL, `request_id` TEXT, " +
                        "`vacancy_id` TEXT, PRIMARY KEY(`key`))",
                )
                it.execSQL(
                    "CREATE TABLE `applications` (`id` TEXT NOT NULL, `summary` TEXT NOT NULL, " +
                        "`is_outdated` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                it.execSQL(
                    "CREATE TABLE `analyses` (`id` TEXT NOT NULL, `vacancy` TEXT NOT NULL, " +
                        "`is_outdated` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                it.execSQL(
                    "CREATE TABLE `changes` (`number` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`application_id` TEXT NOT NULL, `patch` TEXT)",
                )
                it.execSQL(
                    "CREATE TABLE `list_refresh` (`time` INTEGER NOT NULL, `id` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                it.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                it.execSQL("INSERT INTO room_master_table VALUES(42, 'a1367474432631ca671baf6e89a550b0')")
                val summary = Json.encodeToString(row("a", ApplicationStatus.APPLIED, tomorrow))
                it.execSQL("INSERT INTO applications VALUES('a', ?, 0)", arrayOf(summary))
                it.version = 2
            }
            val database = open()
            val saved = database.applications().all().single()
            assertEquals(tomorrow.reminderTime(), saved.toApplication().reminderAt)
            database.close()
        }

    /** The rules are tested without a phone, here the column and its queries are. */
    @Test
    fun theDatabaseRemembersTheReminders() =
        runBlocking {
            dao.replaceAll(listOf(row("a", ApplicationStatus.APPLIED, tomorrow), row("b")), now)
            assertEquals(
                true to false,
                dao
                    .watch("a")
                    .first()
                    ?.toApplication()
                    ?.isReminderAhead to
                    dao
                        .watch("b")
                        .first()
                        ?.toApplication()
                        ?.isReminderAhead,
            )
            dao.reminded(dao.all().map { it.summary })
            assertEquals(tomorrow to null, dao.find("a")?.toApplication()?.let { it.remindedOn to it.reminderAt })
            dao.replaceAll(listOf(row("a", ApplicationStatus.APPLIED, tomorrow)), now)
            assertEquals(
                false,
                dao
                    .watch("a")
                    .first()
                    ?.toApplication()
                    ?.isReminderAhead,
            )
            dao.change("a", ApplicationPatch(nextStepOn = Change.To(LocalDate(2027, 1, 1))), now)
            assertEquals(LocalDate(2027, 1, 1).reminderTime(), dao.find("a")?.toApplication()?.reminderAt)
        }

    private fun open() = Room.databaseBuilder<AppDatabase>(context, FILE).build()

    private fun row(id: String, status: ApplicationStatus = ApplicationStatus.DECIDING, step: LocalDate? = null) =
        ApplicationSummary(id, Application(status, now, step), VacancySummary(VacancyStatus.DONE, createdAt = now))

    private companion object {
        const val FILE = "dao-test.db"
    }
}

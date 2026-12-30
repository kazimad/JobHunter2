package com.jobhunter2.app.presentation.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancySummary
import com.jobhunter2.app.presentation.ui.withLanguage
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** What the system gets (spec 003, FR-20, FR-22 and FR-24). The companies are invented. */
class StepNotificationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val notifications = instrumentation.targetContext.getSystemService(NotificationManager::class.java)
    private var isLocked = false
    private val notice =
        StepNotification(
            instrumentation.targetContext.withLanguage(Locale.forLanguageTag("ru")),
            isLocked = { isLocked },
        )
    private val interview = step("a", ApplicationStatus.INTERVIEW, "Android Tech Lead", "Hollow Pine")
    private val applied = step("b", ApplicationStatus.APPLIED, "Android Engineer", "Modra Labs")
    private val noCompany = step("c", ApplicationStatus.APPLIED, "Kotlin Developer", null)

    @Before
    fun allow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        assertTrue(notice.isAllowed)
    }

    @After
    fun clean() = notifications.cancelAll()

    @Test
    fun oneStep() {
        notice.show(listOf(interview))
        waitFor("Собеседование: Hollow Pine" to "Android Tech Lead, шаг на сегодня")
        notice.show(listOf(noCompany))
        waitFor("Отклик отправлен: Kotlin Developer" to "Шаг на сегодня")
        notice.show(listOf(step("d", ApplicationStatus.OFFER, null, null)))
        waitFor("Оффер: Вакансия без названия" to "Шаг на сегодня")
    }

    /** AC-32. */
    @Test
    fun aLockedPhoneShowsNoCompany() {
        notice.show(listOf(interview))
        waitFor("Собеседование: Hollow Pine" to "Android Tech Lead, шаг на сегодня")
        assertEquals(Notification.VISIBILITY_SECRET, shown()?.visibility)
        isLocked = true
        for (steps in listOf(listOf(interview), listOf(interview, applied))) {
            notice.show(steps)
            waitFor("Есть шаг на сегодня" to null)
            assertEquals(Notification.VISIBILITY_PUBLIC, shown()?.visibility)
            assertNull(shown()?.extras?.getCharSequence(Notification.EXTRA_BIG_TEXT))
        }
    }

    /** AC-29 and AC-63. */
    @Test
    fun severalStepsLeaveOneByOne() {
        notice.show(listOf(interview, applied, noCompany))
        waitFor("Сегодня шаг по 3 откликам" to "Hollow Pine, Modra Labs, Kotlin Developer")
        notice.keep(listOf(applied, noCompany, step("new", ApplicationStatus.OFFER, null, "Brass Lantern")))
        waitFor("Сегодня шаг по 2 откликам" to "Modra Labs, Kotlin Developer")
        notice.keep(listOf(applied))
        waitFor("Отклик отправлен: Modra Labs" to "Android Engineer, шаг на сегодня")
        notice.keep(emptyList())
        waitFor(null)
        // Nothing comes back by itself.
        notice.keep(listOf(applied))
        Thread.sleep(300)
        assertNull(shown())
    }

    private fun shown() = notifications.activeNotifications.singleOrNull()?.notification

    private fun Notification.words() =
        extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() to
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    /** The system needs a moment for every change. */
    private fun waitFor(words: Pair<String, String?>?) {
        repeat(50) {
            if (shown()?.words() == words) return
            Thread.sleep(100)
        }
        assertEquals(words, shown()?.words())
    }

    private fun step(id: String, status: ApplicationStatus, title: String?, company: String?): ApplicationSummary {
        val time = Instant.parse("2026-12-20T10:00:00Z")
        return ApplicationSummary(
            id,
            Application(status, time),
            VacancySummary(VacancyStatus.DONE, title = title, company = company, createdAt = time),
        )
    }
}

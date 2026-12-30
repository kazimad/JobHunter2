package com.jobhunter2.app.presentation.share

import android.app.ActivityManager
import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.jobhunter2.app.CleanApp
import com.jobhunter2.app.JobHunterApp
import com.jobhunter2.app.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Spec 002, FR-1 and FR-18. There is no session, so nothing is sent. */
class ShareActivityTest {
    @get:Rule(order = 0)
    val cleanApp = CleanApp()

    @get:Rule(order = 1)
    val rule = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as JobHunterApp

    @Test
    fun ac21_ac40_textIsSavedAsItIsAndOnlyOnce() =
        share(Intent().putExtra(Intent.EXTRA_TEXT, TEXT).putExtra(Intent.EXTRA_SUBJECT, "A title")) { scenario ->
            waitFor(R.string.failure_signed_out)
            repeat(2) { scenario.recreate() }
            waitFor(R.string.failure_signed_out)
            assertEquals(listOf(TEXT), unsent())
        }

    @Test
    fun ac38_withoutATextThereIsAField() =
        share(Intent().putExtra(Intent.EXTRA_STREAM, "content://example/file.txt")) {
            waitFor(R.string.share_nothing)
            rule.onNode(hasSetTextAction()).assertExists()
            assertEquals(emptyList(), unsent())
        }

    @Test
    fun ac38_hugeTextIsNotSaved() =
        share(Intent().putExtra(Intent.EXTRA_TEXT, "x".repeat(40_001))) {
            waitFor(R.string.share_too_long)
            assertEquals(emptyList(), unsent())
        }

    /** The other app chooses how to open the screen. */
    @Test
    fun ac42_everyTextIsSavedWhileTheLastScreenIsOpen() {
        val ways =
            listOf(
                0,
                Intent.FLAG_ACTIVITY_SINGLE_TOP,
                Intent.FLAG_ACTIVITY_CLEAR_TOP,
                Intent.FLAG_ACTIVITY_NEW_DOCUMENT,
                Intent.FLAG_ACTIVITY_MULTIPLE_TASK,
                0,
            )
        val texts = ways.indices.map { "Vacancy $it" }
        try {
            for ((way, text) in ways zip texts) {
                val shared = intent().putExtra(Intent.EXTRA_TEXT, text)
                app.startActivity(shared.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or way))
                rule.waitUntil(5_000) { text in unsent() }
            }
            assertEquals(texts.toSet(), unsent().toSet())
            rule.waitUntil(5_000) { windows().size == 1 }
        } finally {
            windows().forEach { it.finishAndRemoveTask() }
        }
    }

    /** The person opens the vacancy in another app from the analysis and shares from there. "Back" must find that app (FR-18). */
    @Test
    fun theAppOverTheOldWindowStays() =
        share(Intent().putExtra(Intent.EXTRA_TEXT, TEXT)) { scenario ->
            waitFor(R.string.failure_signed_out)
            scenario.onActivity { it.startActivity(Intent(Settings.ACTION_DATE_SETTINGS)) }

            fun isOtherAppHere() = windows().any { it.taskInfo?.topActivity?.packageName == "com.android.settings" }
            rule.waitUntil(5_000, ::isOtherAppHere)
            val shared = intent().putExtra(Intent.EXTRA_TEXT, "Another vacancy")
            app.startActivity(shared.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitFor(R.string.failure_signed_out)
            assertEquals(setOf(TEXT, "Another vacancy"), unsent().toSet())
            assertTrue(isOtherAppHere())
            windows().forEach { it.finishAndRemoveTask() }
        }

    @Test
    fun otherAppsFindTheAppForATextOnly() {
        fun targets(type: String) =
            app.packageManager
                .queryIntentActivities(Intent(Intent.ACTION_SEND).setType(type).setPackage(app.packageName), 0)
                .map { it.activityInfo.name }
        assertEquals(listOf(ShareActivity::class.java.name), targets("text/plain"))
        assertEquals(emptyList(), targets("image/png"))
    }

    private fun share(intent: Intent, test: (ActivityScenario<ShareActivity>) -> Unit) {
        ActivityScenario.launch<ShareActivity>(intent().putExtras(intent)).use(test)
    }

    private fun intent() = Intent(app, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")

    private fun windows() =
        app.getSystemService(ActivityManager::class.java).appTasks.filter {
            it.taskInfo?.baseActivity?.className == ShareActivity::class.java.name
        }

    private fun waitFor(
        @StringRes id: Int,
    ) = rule.waitUntil(5_000) { rule.onAllNodesWithText(app.getString(id)).fetchSemanticsNodes().isNotEmpty() }

    private fun unsent() =
        runBlocking {
            app.graph.client.outbox.unsent
                .first()
                .map { it.text }
        }

    private companion object {
        const val TEXT = "Senior Android Developer\nhttps://jobs.example.com/offer/42?utm_source=x "
    }
}

package com.jobhunter2.app.share

import android.content.Intent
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

/** Spec 002, FR-1 and FR-18. There is no token, so nothing is sent. */
class ShareActivityTest {
    @get:Rule(order = 0)
    val cleanApp = CleanApp()

    @get:Rule(order = 1)
    val rule = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as JobHunterApp

    @Test
    fun ac21_ac40_textIsSavedAsItIsAndOnlyOnce() =
        share(Intent().putExtra(Intent.EXTRA_TEXT, TEXT).putExtra(Intent.EXTRA_SUBJECT, "A title")) { scenario ->
            waitFor(R.string.failure_not_connected)
            repeat(2) { scenario.recreate() }
            waitFor(R.string.failure_not_connected)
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
        val shared =
            Intent(
                intent,
            ).setClass(app, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
        ActivityScenario.launch<ShareActivity>(shared).use(test)
    }

    private fun waitFor(
        @StringRes id: Int,
    ) = rule.waitUntil(5_000) { rule.onAllNodesWithText(app.getString(id)).fetchSemanticsNodes().isNotEmpty() }

    private fun unsent() =
        runBlocking {
            app.outbox.unsent
                .first()
                .map { it.text }
        }

    private companion object {
        const val TEXT = "Senior Android Developer\nhttps://jobs.example.com/offer/42?utm_source=x "
    }
}

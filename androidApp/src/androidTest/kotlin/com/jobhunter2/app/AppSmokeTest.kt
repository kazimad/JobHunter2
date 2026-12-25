package com.jobhunter2.app

import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource

/** Needs a phone or an emulator: `./gradlew :androidApp:connectedDebugAndroidTest`. */
class AppSmokeTest {
    /** The app may have a token from the last time. It must go before the app reads it. */
    @get:Rule(order = 0)
    val noToken =
        object : ExternalResource() {
            override fun before() {
                val context = InstrumentationRegistry.getInstrumentation().targetContext
                context.filesDir.resolve("datastore").deleteRecursively()
            }
        }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    /** Without a token every test starts on the form for it. */
    @Before
    fun closeConnection() {
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(text(R.string.connection_heading)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
    }

    @Test
    fun tabsOpenAndBackReturnsToTheList() {
        rule.onNodeWithText(text(R.string.applications_empty_title)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.profile_title)).performClick()
        rule.onNodeWithText(text(R.string.profile_not_connected)).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText(text(R.string.applications_empty_title)).assertIsDisplayed()
    }

    @Test
    fun textSurvivesRecreationAndTheWayToTheToken() {
        rule.onNodeWithText(text(R.string.applications_paste)).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.paste_submit)).performScrollTo().assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextInput(LINK)
        rule.activityRule.scenario.recreate()
        rule.onNodeWithText(LINK).assertExists()
        rule
            .onNodeWithText(text(R.string.paste_submit))
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(text(R.string.failure_not_connected)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(text(R.string.connection_enter_token)).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.connection_heading)).assertIsDisplayed()
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
        rule.onNodeWithText(LINK).assertExists()
        rule.onNodeWithText(text(R.string.failure_not_connected)).assertDoesNotExist()
    }

    private fun text(
        @StringRes id: Int,
    ) = rule.activity.getString(id)

    private companion object {
        const val LINK = "https://jobs.example/android-lead"
    }
}

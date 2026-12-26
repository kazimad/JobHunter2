package com.jobhunter2.app

import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Needs a phone or an emulator: `./gradlew :androidApp:connectedDebugAndroidTest`. */
class AppSmokeTest {
    @get:Rule(order = 0)
    val cleanApp = CleanApp()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    /** Without a token every test starts on the form for it. */
    @Before
    fun closeConnection() {
        waitFor(R.string.connection_heading)
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
    }

    @Test
    fun tabsOpenAndBackReturnsToTheList() {
        // Nobody knows if the list is empty.
        rule.onNodeWithText(text(R.string.failure_not_connected)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.profile_title)).performClick()
        rule.onNodeWithText(text(R.string.profile_not_connected)).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText(text(R.string.failure_not_connected)).assertIsDisplayed()
    }

    @Test
    fun textSurvivesRecreationAndWaitsForTheToken() {
        rule.onNodeWithText(text(R.string.applications_add)).performClick()
        rule.onNodeWithText(text(R.string.paste_submit)).performScrollTo().assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextInput(LINK)
        rule.activityRule.scenario.recreate()
        rule.onNodeWithText(LINK).assertExists()
        rule
            .onNodeWithText(text(R.string.paste_submit))
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        waitFor(R.string.failure_not_connected)
        rule.onNodeWithText(text(R.string.connection_enter_token)).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.connection_heading)).assertIsDisplayed()
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
        // The vacancy waits in the list, and the user can change their mind.
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
        rule.onNodeWithText(LINK).assertIsDisplayed().performClick()
        waitFor(R.string.failure_not_connected)
        rule.onNodeWithText(text(R.string.delete)).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.delete_title)).assertIsDisplayed()
        rule.onAllNodesWithText(text(R.string.delete)).onLast().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText(LINK).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText(text(R.string.applications_add)).assertIsDisplayed()
    }

    /** Spec 004: without a token the form of the criteria sends the user to the form for the token. */
    @Test
    fun criteriaNeedATokenAndBackReturnsToTheProfile() {
        rule.onNodeWithText(text(R.string.profile_title)).performClick()
        rule.onNodeWithText(text(R.string.criteria_title)).performClick()
        waitFor(R.string.failure_not_connected)
        rule.onNodeWithText(text(R.string.connection_enter_token)).performClick()
        rule.onNodeWithText(text(R.string.connection_heading)).assertIsDisplayed()
        repeat(2) { rule.onNodeWithContentDescription(text(R.string.back)).performClick() }
        rule.onNodeWithText(text(R.string.profile_not_connected)).assertIsDisplayed()
    }

    /** Spec 004, AC-45. */
    @Test
    fun thePrivacyPolicyOpensWithoutATokenAndANetwork() {
        rule.onNodeWithText(text(R.string.profile_title)).performClick()
        rule.onNodeWithText(text(R.string.privacy_title)).performClick()
        val texts =
            listOf(
                R.string.privacy_server_text,
                R.string.privacy_phone_text,
                R.string.privacy_claude_text,
                R.string.privacy_sites_text,
                R.string.privacy_logs_text,
                R.string.privacy_deletion_text,
            )
        for (id in texts) rule.onNodeWithText(text(id)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
        rule.onNodeWithText(text(R.string.profile_not_connected)).assertIsDisplayed()
    }

    /** Spec 003, FR-20 and AC-66: what the notification opens. */
    @Test
    fun aNotificationOpensItsApplicationAndBackReturnsToTheList() {
        val app = rule.activity.application as JobHunterApp
        val open = { id: String? -> rule.activity.startActivity(MainActivity.openSteps(rule.activity, id)) }
        rule.onNodeWithText(text(R.string.profile_title)).performClick()
        // Without a token the server cannot say that there is no such vacancy.
        runBlocking { app.applications.accepted(ID) }
        open(ID)
        waitFor(R.string.analysis_title)
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
        rule.onNodeWithText(text(R.string.profile_not_connected)).assertIsDisplayed()
        open(null)
        waitFor(R.string.applications_add)
        // Any app can send any id.
        open("../profile")
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.applications_add)).assertIsDisplayed()
        runBlocking { app.applications.gone(ID) }
    }

    private fun waitFor(
        @StringRes id: Int,
    ) = rule.waitUntil(5_000) { rule.onAllNodesWithText(text(id)).fetchSemanticsNodes().isNotEmpty() }

    private fun text(
        @StringRes id: Int,
    ) = rule.activity.getString(id)

    private companion object {
        const val ID = "01a2adae-1eff-770f-b241-f5c1cd6314d6"
        const val LINK = "https://jobs.example/android-lead"
    }
}

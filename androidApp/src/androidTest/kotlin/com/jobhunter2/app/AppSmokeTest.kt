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
import com.jobhunter2.app.data.storage.RoomApplicationRepository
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

    /** Without a session every test starts on the sign-in. */
    @Before
    fun closeSignIn() {
        waitFor(R.string.sign_in_heading)
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
    }

    @Test
    fun tabsOpenAndBackReturnsToTheList() {
        // Nobody knows if the list is empty.
        rule.onNodeWithText(text(R.string.failure_signed_out)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.profile_title)).performClick()
        rule.onNodeWithText(text(R.string.profile_signed_out)).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText(text(R.string.failure_signed_out)).assertIsDisplayed()
    }

    @Test
    fun textSurvivesRecreationAndWaitsForTheSignIn() {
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
        waitFor(R.string.failure_signed_out)
        rule.onNodeWithText(text(R.string.sign_in)).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.sign_in_heading)).assertIsDisplayed()
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
        // The vacancy waits in the list, and the user can change their mind.
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
        rule.onNodeWithText(LINK).assertIsDisplayed().performClick()
        waitFor(R.string.failure_signed_out)
        rule.onNodeWithText(text(R.string.delete)).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.delete_title)).assertIsDisplayed()
        rule.onAllNodesWithText(text(R.string.delete)).onLast().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText(LINK).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText(text(R.string.applications_add)).assertIsDisplayed()
    }

    /** Spec 004: without a session the form of the criteria sends the user to the sign-in. */
    @Test
    fun criteriaNeedASignInAndBackReturnsToTheProfile() {
        rule.onNodeWithText(text(R.string.profile_title)).performClick()
        rule.onNodeWithText(text(R.string.criteria_title)).performClick()
        waitFor(R.string.failure_signed_out)
        rule.onNodeWithText(text(R.string.sign_in)).performClick()
        rule.onNodeWithText(text(R.string.sign_in_heading)).assertIsDisplayed()
        repeat(2) { rule.onNodeWithContentDescription(text(R.string.back)).performClick() }
        rule.onNodeWithText(text(R.string.profile_signed_out)).assertIsDisplayed()
    }

    /** Spec 005, AC-11. No test has a server, so its first request fails. */
    @Test
    fun withoutAServerTheSignInSaysSoAndTheButtonStays() {
        rule.onNodeWithText(text(R.string.sign_in)).performClick()
        repeat(2) {
            rule
                .onNodeWithText(text(R.string.sign_in_google))
                .performScrollTo()
                .assertIsEnabled()
                .performClick()
            waitFor(R.string.sign_in_no_answer)
        }
    }

    /** Spec 004, AC-45. */
    @Test
    fun thePrivacyPolicyOpensWithoutASessionAndANetwork() {
        rule.onNodeWithText(text(R.string.profile_title)).performClick()
        rule.onNodeWithText(text(R.string.privacy_title)).performClick()
        val texts =
            listOf(
                R.string.privacy_server_text,
                R.string.privacy_phone_text,
                R.string.privacy_google_text,
                R.string.privacy_claude_text,
                R.string.privacy_sites_text,
                R.string.privacy_logs_text,
                R.string.privacy_crashes_text,
                R.string.privacy_deletion_text,
            )
        for (id in texts) rule.onNodeWithText(text(id)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
        rule.onNodeWithText(text(R.string.profile_signed_out)).assertIsDisplayed()
    }

    /** Spec 005, AC-35: another person can sign in through the window of "Share", and this one knows nothing about it. */
    @Test
    fun theScreensOfTheOldPersonCloseWhenAnotherOneComes() {
        val app = rule.activity.application as JobHunterApp
        runBlocking {
            app.graph.client.sessions
                .save("session-1", "person-1")
        }
        rule.onNodeWithText(text(R.string.profile_title)).performClick()
        rule.onNodeWithText(text(R.string.cv_title)).performClick()
        waitFor(R.string.failure_server_silent)
        runBlocking {
            app.graph.client.sessions
                .save("session-2", "person-1")
        }
        rule.onNodeWithText(text(R.string.failure_server_silent)).assertIsDisplayed()
        runBlocking {
            app.graph.client.sessions
                .save("session-3", "person-2")
        }
        waitFor(R.string.sign_out)
    }

    /** Spec 003, FR-20 and AC-66: what the notification opens. */
    @Test
    fun aNotificationOpensItsApplicationAndBackReturnsToTheList() {
        val app = rule.activity.application as JobHunterApp
        val open = { id: String? -> rule.activity.startActivity(MainActivity.openSteps(rule.activity, id)) }
        rule.onNodeWithText(text(R.string.profile_title)).performClick()
        // Without a session the server cannot say that there is no such vacancy.
        val applications = app.graph.client.applications as RoomApplicationRepository
        runBlocking { applications.accepted(ID) }
        open(ID)
        waitFor(R.string.analysis_title)
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
        rule.onNodeWithText(text(R.string.profile_signed_out)).assertIsDisplayed()
        open(null)
        waitFor(R.string.applications_add)
        // Any app can send any id.
        open("../profile")
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.applications_add)).assertIsDisplayed()
        runBlocking { applications.gone(ID) }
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

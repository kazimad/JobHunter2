package com.jobhunter2.app

import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test

/** Needs a phone or an emulator: `./gradlew :androidApp:connectedDebugAndroidTest`. */
class AppSmokeTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun tabsOpenAndBackReturnsToTheList() {
        rule.onNodeWithText(text(R.string.applications_empty_title)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.profile_title)).performClick()
        rule.onNodeWithText(text(R.string.profile_empty_title)).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText(text(R.string.applications_empty_title)).assertIsDisplayed()
    }

    @Test
    fun pastedTextSurvivesRecreationAndSubmit() {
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
        rule.onNodeWithText(text(R.string.paste_not_connected)).assertExists()
        rule.onNodeWithText(LINK).assertExists()
        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
        rule.onNodeWithText(text(R.string.applications_empty_title)).assertIsDisplayed()
    }

    private fun text(
        @StringRes id: Int,
    ) = rule.activity.getString(id)

    private companion object {
        const val LINK = "https://jobs.example/android-lead"
    }
}

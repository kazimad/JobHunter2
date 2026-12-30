package com.jobhunter2.app.presentation.sending

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.jobhunter2.app.InLanguage
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** Spec 005, FR-26: when the limit opens in the time of this phone. */
class OutgoingTextTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theLimitSaysWhenItOpens() {
        val tomorrow =
            LocalDate
                .now()
                .plusDays(1)
                .atTime(1, 0)
                .atZone(ZoneId.systemDefault())
        val texts =
            mapOf(
                Instant.fromEpochSeconds(tomorrow.toEpochSecond()) to
                    "Лимит на сегодня исчерпан. Он откроется ${tomorrow.dayOfMonth}",
                // The answer of yesterday is still on the phone.
                Clock.System.now() - 1.minutes to "Лимит был исчерпан, теперь он снова открыт.",
                // An old server does not say the time.
                null to "Лимит на сегодня исчерпан.",
            )
        rule.setContent {
            InLanguage("ru") {
                Column {
                    texts.keys.forEach { Text(outgoingText(OutgoingStatus.LIMIT_REACHED, it)) }
                }
            }
        }
        for ((opensAt, text) in texts) {
            rule.onNodeWithText(text, substring = opensAt != null).assertIsDisplayed()
        }
    }
}

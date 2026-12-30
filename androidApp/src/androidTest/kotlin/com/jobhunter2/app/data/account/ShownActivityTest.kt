package com.jobhunter2.app.data.account

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The window of Google opens above this activity (spec 005, FR-1). */
class ShownActivityTest {
    @Test
    fun itIsTheOneOnTheScreenAlsoAfterARotation() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val shown = ShownActivity()
        app.registerActivityLifecycleCallbacks(shown)
        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity { assertSame(it, shown.activity) }
                scenario.recreate()
                scenario.onActivity { assertSame(it, shown.activity) }
            }
            assertNull(shown.activity)
        } finally {
            app.unregisterActivityLifecycleCallbacks(shown)
        }
    }
}

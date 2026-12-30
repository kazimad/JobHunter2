package com.jobhunter2.app

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource

/** The app may have a session and vacancies from the last time. Without a session no test sends anything. */
class CleanApp : ExternalResource() {
    override fun before() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as JobHunterApp
        if (!isDatabaseClean) app.deleteDatabase("app.db")
        isDatabaseClean = true
        runBlocking {
            app.graph.client.account
                .clearPhone()
        }
    }

    private companion object {
        /** An open database cannot be deleted, and all tests share one process. */
        var isDatabaseClean = false
    }
}

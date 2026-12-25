package com.jobhunter2.app

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource

/** The app may have a token and vacancies from the last time. Without a token no test sends anything. */
class CleanApp : ExternalResource() {
    override fun before() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as JobHunterApp
        // Works only before the app reads the token for the first time.
        app.filesDir.resolve("datastore").deleteRecursively()
        runBlocking {
            app.outbox.unsent
                .first()
                .forEach { app.outbox.delete(it.key) }
        }
    }
}

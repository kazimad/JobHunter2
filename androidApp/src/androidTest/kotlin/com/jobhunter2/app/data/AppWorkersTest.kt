package com.jobhunter2.app.data

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.jobhunter2.app.JobHunterApp
import com.jobhunter2.app.data.outbox.OutboxWorker
import com.jobhunter2.app.data.reminders.ReminderWorker
import org.junit.Test

/** The names are texts on purpose: they are in the databases of phones, so nobody may change them together with a class. */
class AppWorkersTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val workers = (context.applicationContext as JobHunterApp).graph.workers

    @Test
    fun aWorkFromAnOldVersionStillRuns() {
        create<OutboxWorker>("com.jobhunter2.app.outbox.OutboxWorker")
        create<ReminderWorker>("com.jobhunter2.app.reminders.ReminderWorker")
    }

    @Test
    fun aNewWorkRuns() {
        create<OutboxWorker>("com.jobhunter2.app.data.outbox.OutboxWorker")
        create<ReminderWorker>("com.jobhunter2.app.data.reminders.ReminderWorker")
    }

    /** The builder takes only a class, so the name comes in between. It fails when the worker has another class. */
    private inline fun <reified W : ListenableWorker> create(name: String) {
        val renamed =
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ) = checkNotNull(workers.createWorker(appContext, name, workerParameters))
            }
        TestListenableWorkerBuilder<W>(context)
            .setWorkerFactory(renamed)
            .build()
    }
}

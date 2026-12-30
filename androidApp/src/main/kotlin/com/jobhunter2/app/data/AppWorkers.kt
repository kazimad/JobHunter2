package com.jobhunter2.app.data

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.jobhunter2.app.data.outbox.OutboxWorker
import com.jobhunter2.app.data.reminders.ReminderWorker
import dev.zacsweers.metro.Inject

/**
 * WorkManager keeps the full name of a class in its database, also over an update of the app. A reminder can wait there for months, so the
 * names that the classes had before ADR-044 must work too.
 */
@Inject
class AppWorkers(
    private val outbox: OutboxWorker.Factory,
    private val reminder: ReminderWorker.Factory,
) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? =
        when (workerClassName) {
            OutboxWorker::class.java.name, "com.jobhunter2.app.outbox.OutboxWorker" ->
                outbox.create(appContext, workerParameters)
            ReminderWorker::class.java.name, "com.jobhunter2.app.reminders.ReminderWorker" ->
                reminder.create(appContext, workerParameters)
            // WorkManager has workers of its own.
            else -> null
        }
}

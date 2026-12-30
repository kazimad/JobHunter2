package com.jobhunter2.app.data.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jobhunter2.app.JobHunterApp
import com.jobhunter2.app.domain.reminders.Reminders
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Instant
import kotlin.time.toJavaDuration

/** Wakes the app up for the next reminder. WorkManager keeps it after a restart of the phone. */
@AssistedInject
class ReminderWorker(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val reminders: Reminders,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        reminders.remind()
        return Result.success()
    }

    @AssistedFactory
    fun interface Factory {
        fun create(context: Context, parameters: WorkerParameters): ReminderWorker
    }

    companion object {
        private const val NAME = "reminder"

        fun schedule(context: Context, time: Instant?) {
            val works = WorkManager.getInstance(context)
            if (time == null) {
                works.cancelUniqueWork(NAME)
                return
            }
            val delay = (time - Clock.System.now()).coerceAtLeast(ZERO)
            val request = OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(delay.toJavaDuration()).build()
            works.enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/** WorkManager counts a delay, so a new time or time zone would move the reminder away from 9:00 (FR-21). */
class ClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_TIMEZONE_CHANGED && intent.action != Intent.ACTION_TIME_CHANGED) return
        val client = (context.applicationContext as JobHunterApp).graph.client
        val work = goAsync()
        client.scope.launch {
            try {
                client.reminders.plan()
            } finally {
                work.finish()
            }
        }
    }
}

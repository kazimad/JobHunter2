package com.jobhunter2.app.data.outbox

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.domain.outbox.Outbox
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import java.util.concurrent.TimeUnit

/** Sends what waits when the network is back, also after the death of the process and a restart of the phone. */
@AssistedInject
class OutboxWorker(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val applications: ApplicationRepository,
    private val outbox: Outbox,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val failure = applications.push()
        val isSent = outbox.sendAll()
        // Without a session another try is useless.
        return if (isSent && (failure == null || failure.needsSignIn)) Result.success() else Result.retry()
    }

    @AssistedFactory
    fun interface Factory {
        fun create(context: Context, parameters: WorkerParameters): OutboxWorker
    }

    companion object {
        private const val NAME = "outbox"

        /** Replaces the old request: it could be in the middle of a long pause, and a request that was cut off is repeated safely. */
        fun schedule(context: Context) {
            val request =
                OneTimeWorkRequestBuilder<OutboxWorker>()
                    .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

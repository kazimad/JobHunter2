package com.jobhunter2.app

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.preferences.preferencesDataStore
import androidx.room3.Room
import androidx.work.Configuration
import com.jobhunter2.app.data.AppWorkers
import com.jobhunter2.app.data.account.DropPersonalToken
import com.jobhunter2.app.data.account.EncryptedSessionStore
import com.jobhunter2.app.data.account.KeystoreCipher
import com.jobhunter2.app.data.account.PhoneGoogleAccounts
import com.jobhunter2.app.data.account.ShownActivity
import com.jobhunter2.app.data.crashes.reportCrashes
import com.jobhunter2.app.data.outbox.OutboxWorker
import com.jobhunter2.app.data.reminders.ReminderWorker
import com.jobhunter2.app.data.storage.AppDatabase
import com.jobhunter2.app.di.clientGraphFactory
import com.jobhunter2.app.presentation.reminders.StepNotification
import io.ktor.client.engine.okhttp.OkHttp

private val Application.connectionStore by preferencesDataStore(
    name = "connection",
    produceMigrations = { listOf(DropPersonalToken) },
)

/** The parts of Android. Everything else is in [client], which the iPhone has too (ADR-037). */
class JobHunterApp :
    Application(),
    Configuration.Provider {
    override val workManagerConfiguration get() = Configuration.Builder().setWorkerFactory(AppWorkers()).build()
    private val shownActivity = ShownActivity()
    val stepNotification by lazy { StepNotification(this) }
    val client by lazy {
        clientGraphFactory().create(
            serverUrl = BuildConfig.SERVER_URL,
            engine = OkHttp.create(),
            sessions = EncryptedSessionStore(connectionStore, KeystoreCipher()),
            databaseBuilder = Room.databaseBuilder<AppDatabase>(this, "app.db"),
            google = PhoneGoogleAccounts(this, BuildConfig.GOOGLE_CLIENT_ID, shownActivity::activity),
            stepNotice = stepNotification,
            network = ::isOnline,
            sendingSchedule = { OutboxWorker.schedule(this) },
            reminderSchedule = { days -> ReminderWorker.schedule(this, days.firstOrNull()?.time) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(shownActivity)
        reportCrashes(this)
    }

    private fun isOnline(): Boolean {
        val networks = getSystemService(ConnectivityManager::class.java)
        val network = networks.getNetworkCapabilities(networks.activeNetwork)
        return network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
}

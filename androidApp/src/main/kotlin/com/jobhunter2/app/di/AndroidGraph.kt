package com.jobhunter2.app.di

import android.app.Application
import androidx.room3.Room
import com.jobhunter2.app.BuildConfig
import com.jobhunter2.app.data.AppWorkers
import com.jobhunter2.app.data.account.EncryptedSessionStore
import com.jobhunter2.app.data.account.KeystoreCipher
import com.jobhunter2.app.data.account.PhoneGoogleAccounts
import com.jobhunter2.app.data.account.ShownActivity
import com.jobhunter2.app.data.account.connectionStore
import com.jobhunter2.app.data.outbox.OutboxWorker
import com.jobhunter2.app.data.outbox.PhoneNetwork
import com.jobhunter2.app.data.reminders.ReminderWorker
import com.jobhunter2.app.data.storage.AppDatabase
import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.reminders.Reminders
import com.jobhunter2.app.presentation.reminders.StepNotification
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import io.ktor.client.engine.okhttp.OkHttp

/** Not the scope of [ClientGraph]: Metro then refuses to make a second object of a class that must be one, for example of [Reminders]. */
abstract class AndroidScope private constructor()

/** The parts of Android, and [client] that is made of them (ADR-045). */
@DependencyGraph(AndroidScope::class)
interface AndroidGraph {
    val client: ClientGraph
    val stepNotification: StepNotification
    val shownActivity: ShownActivity
    val workers: AppWorkers

    @SingleIn(AndroidScope::class)
    @Provides
    fun client(app: Application, shownActivity: ShownActivity, stepNotification: StepNotification): ClientGraph =
        clientGraphFactory().create(
            serverUrl = BuildConfig.SERVER_URL,
            engine = OkHttp.create(),
            sessions = EncryptedSessionStore(app.connectionStore, KeystoreCipher()),
            databaseBuilder = Room.databaseBuilder<AppDatabase>(app, "app.db"),
            google = PhoneGoogleAccounts(app, BuildConfig.GOOGLE_CLIENT_ID, shownActivity::activity),
            stepNotice = stepNotification,
            network = PhoneNetwork(app),
            sendingSchedule = { OutboxWorker.schedule(app) },
            reminderSchedule = { days -> ReminderWorker.schedule(app, days.firstOrNull()?.time) },
        )

    @SingleIn(AndroidScope::class)
    @Provides
    fun shownActivity(): ShownActivity = ShownActivity()

    @SingleIn(AndroidScope::class)
    @Provides
    fun stepNotification(app: Application): StepNotification = StepNotification(app)

    @Provides
    fun applications(client: ClientGraph): ApplicationRepository = client.applications

    @Provides
    fun outbox(client: ClientGraph): Outbox = client.outbox

    @Suppress("CONFLICTING_PROVIDES_SCOPE") // It is the object of the other graph, not a second one.
    @Provides
    fun reminders(client: ClientGraph): Reminders = client.reminders

    @DependencyGraph.Factory
    fun interface Factory {
        fun create(
            @Provides app: Application,
        ): AndroidGraph
    }
}

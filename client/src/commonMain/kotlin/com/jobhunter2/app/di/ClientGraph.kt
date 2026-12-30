package com.jobhunter2.app.di

import androidx.room3.RoomDatabase
import com.jobhunter2.app.account.SessionStore
import com.jobhunter2.app.analysis.AnalysisViewModel
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.applications.ApplicationsViewModel
import com.jobhunter2.app.outbox.Outbox
import com.jobhunter2.app.outbox.OutgoingDao
import com.jobhunter2.app.reminders.Reminders
import com.jobhunter2.app.reminders.StepDay
import com.jobhunter2.app.reminders.StepNotice
import com.jobhunter2.app.sending.SendingViewModel
import com.jobhunter2.app.storage.AppDatabase
import com.jobhunter2.app.storage.ApplicationDao
import com.jobhunter2.app.storage.ApplicationRepository
import com.jobhunter2.app.storage.readAgain
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** T62: a trial. The parts of the platform come through the factory, the rest is made here. */
fun interface Network {
    fun isOnline(): Boolean
}

fun interface SendingSchedule {
    fun schedule()
}

fun interface ReminderSchedule {
    fun schedule(days: List<StepDay>)
}

@DependencyGraph(AppScope::class)
internal interface ClientGraph {
    val api: JobHunterApi
    val applications: ApplicationRepository
    val outbox: Outbox
    val reminders: Reminders
    val database: AppDatabase

    fun applicationsViewModel(): ApplicationsViewModel

    val analysisViewModel: AnalysisViewModel.Factory
    val sendingViewModel: SendingViewModel.Factory

    @SingleIn(AppScope::class)
    @Provides
    fun api(
        @ServerUrl serverUrl: String,
        sessions: SessionStore,
        engine: HttpClientEngine,
    ): JobHunterApi = JobHunterApi(serverUrl, sessions, engine)

    @SingleIn(AppScope::class)
    @Provides
    fun database(builder: RoomDatabase.Builder<AppDatabase>): AppDatabase = builder.build()

    @SingleIn(AppScope::class)
    @Provides
    fun applicationDao(database: AppDatabase, looks: MutableStateFlow<Int>): ApplicationDao =
        database.applications().readAgain(looks)

    @SingleIn(AppScope::class)
    @Provides
    fun outgoingDao(database: AppDatabase, looks: MutableStateFlow<Int>): OutgoingDao =
        database.outgoing().readAgain(looks)

    @SingleIn(AppScope::class)
    @Provides
    fun applications(
        dao: ApplicationDao,
        api: JobHunterApi,
        scope: CoroutineScope,
        sending: SendingSchedule,
        reminders: Reminders,
    ): ApplicationRepository =
        ApplicationRepository(dao, api, scope, sending::schedule)
            // Nothing changes a date without this object, so the reminders follow it from the start.
            .also { scope.launch { reminders.follow() } }

    @SingleIn(AppScope::class)
    @Provides
    fun reminders(dao: ApplicationDao, notice: StepNotice, schedule: ReminderSchedule): Reminders =
        Reminders(dao, notice, schedule::schedule)

    @SingleIn(AppScope::class)
    @Provides
    fun outbox(
        dao: OutgoingDao,
        api: JobHunterApi,
        applications: ApplicationRepository,
        scope: CoroutineScope,
        network: Network,
        sending: SendingSchedule,
    ): Outbox = Outbox(dao, api, applications, scope, network::isOnline, sending::schedule)

    @DependencyGraph.Factory
    fun interface Factory {
        fun create(
            @Provides @ServerUrl serverUrl: String,
            @Provides engine: HttpClientEngine,
            @Provides sessions: SessionStore,
            @Provides databaseBuilder: RoomDatabase.Builder<AppDatabase>,
            @Provides scope: CoroutineScope,
            @Provides looks: MutableStateFlow<Int>,
            @Provides network: Network,
            @Provides sending: SendingSchedule,
            @Provides stepNotice: StepNotice,
            @Provides reminders: ReminderSchedule,
        ): ClientGraph
    }
}

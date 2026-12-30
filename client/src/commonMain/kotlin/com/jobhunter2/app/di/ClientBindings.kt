package com.jobhunter2.app.di

import androidx.room3.RoomDatabase
import com.jobhunter2.app.data.api.JobHunterApi
import com.jobhunter2.app.data.outbox.OutgoingDao
import com.jobhunter2.app.data.outbox.RoomOutbox
import com.jobhunter2.app.data.profile.OldAnswers
import com.jobhunter2.app.data.profile.ServerProfileRepository
import com.jobhunter2.app.data.storage.AppDatabase
import com.jobhunter2.app.data.storage.ApplicationDao
import com.jobhunter2.app.data.storage.RoomApplicationRepository
import com.jobhunter2.app.data.storage.RoomReminderStore
import com.jobhunter2.app.data.storage.clear
import com.jobhunter2.app.data.storage.readAgain
import com.jobhunter2.app.domain.Looks
import com.jobhunter2.app.domain.account.SessionStore
import com.jobhunter2.app.domain.account.SignInServer
import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.outbox.SendingSchedule
import com.jobhunter2.app.domain.profile.ProfileRepository
import com.jobhunter2.app.domain.reminders.ReminderStore
import com.jobhunter2.app.domain.reminders.Reminders
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Binds
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.Qualifier
import dev.zacsweers.metro.SingleIn
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Without it any text could become the address of the server. */
@Qualifier
annotation class ServerUrl

/** How [ClientGraph] makes what a constructor alone cannot say: the interfaces of the domain and the objects of the libraries. */
@BindingContainer
internal interface ClientBindings {
    @Binds
    val RoomApplicationRepository.applications: ApplicationRepository

    @Binds
    val RoomApplicationRepository.oldAnswers: OldAnswers

    @Binds
    val RoomOutbox.outbox: Outbox

    @Binds
    val RoomReminderStore.reminderStore: ReminderStore

    @Binds
    val ServerProfileRepository.profiles: ProfileRepository

    @Binds
    val JobHunterApi.signInServer: SignInServer

    companion object {
        @SingleIn(AppScope::class)
        @Provides
        fun scope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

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
        fun applicationDao(database: AppDatabase, looks: Looks): ApplicationDao =
            database.applications().readAgain(looks.number)

        @SingleIn(AppScope::class)
        @Provides
        fun outgoingDao(database: AppDatabase, looks: Looks): OutgoingDao = database.outgoing().readAgain(looks.number)

        @SingleIn(AppScope::class)
        @Provides
        fun roomApplications(
            dao: ApplicationDao,
            api: JobHunterApi,
            scope: CoroutineScope,
            schedule: SendingSchedule,
            database: AppDatabase,
            reminders: Reminders,
        ): RoomApplicationRepository =
            RoomApplicationRepository(dao, api, scope, schedule, clearTables = { database.clear() })
                // Nothing changes a date without this object, so the reminders follow it from the start.
                .also { scope.launch { reminders.follow() } }
    }
}

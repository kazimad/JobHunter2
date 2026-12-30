package com.jobhunter2.app.di

import androidx.room3.RoomDatabase
import com.jobhunter2.app.data.api.JobHunterApi
import com.jobhunter2.app.data.outbox.RoomOutbox
import com.jobhunter2.app.data.profile.ServerProfileRepository
import com.jobhunter2.app.data.storage.AppDatabase
import com.jobhunter2.app.data.storage.RoomApplicationRepository
import com.jobhunter2.app.data.storage.RoomReminderStore
import com.jobhunter2.app.data.storage.clear
import com.jobhunter2.app.data.storage.readAgain
import com.jobhunter2.app.domain.AppResume
import com.jobhunter2.app.domain.Looks
import com.jobhunter2.app.domain.account.Account
import com.jobhunter2.app.domain.account.DataDeletion
import com.jobhunter2.app.domain.account.GoogleAccounts
import com.jobhunter2.app.domain.account.SessionStore
import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.domain.outbox.Network
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.outbox.SendingSchedule
import com.jobhunter2.app.domain.profile.ProfileRepository
import com.jobhunter2.app.domain.reminders.ReminderSchedule
import com.jobhunter2.app.domain.reminders.Reminders
import com.jobhunter2.app.domain.reminders.StepNotice
import com.jobhunter2.app.presentation.account.SignInViewModel
import com.jobhunter2.app.presentation.analysis.AnalysisViewModel
import com.jobhunter2.app.presentation.applications.ApplicationsViewModel
import com.jobhunter2.app.presentation.navigation.Analysis
import com.jobhunter2.app.presentation.navigation.Paste
import com.jobhunter2.app.presentation.navigation.Sending
import com.jobhunter2.app.presentation.paste.PasteViewModel
import com.jobhunter2.app.presentation.profile.CriteriaViewModel
import com.jobhunter2.app.presentation.profile.CvViewModel
import com.jobhunter2.app.presentation.profile.ProfileViewModel
import com.jobhunter2.app.presentation.sending.SendingViewModel
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Everything of both apps that lives as long as the app. There are few objects, so they are created by hand (ADR-018). The parameters
 * are what every system does in its own way (ADR-038).
 */
class ClientContainer(
    serverUrl: String,
    engine: HttpClientEngine,
    val sessions: SessionStore,
    databaseBuilder: RoomDatabase.Builder<AppDatabase>,
    google: GoogleAccounts,
    stepNotice: StepNotice,
    private val network: Network,
    sendingSchedule: SendingSchedule,
    reminderSchedule: ReminderSchedule,
) {
    /** For work that must not stop together with a screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val api = JobHunterApi(serverUrl, sessions, engine)
    private val database by lazy { databaseBuilder.build() }
    private val looks = Looks()
    private val saved by lazy { database.applications().readAgain(looks.number) }
    private val outgoing by lazy { database.outgoing().readAgain(looks.number) }
    private val roomApplications by lazy {
        RoomApplicationRepository(saved, api, scope, sendingSchedule, clearTables = { database.clear() })
            // Nothing changes a date without this object, so the reminders follow it from the start.
            .also { scope.launch { reminders.follow() } }
    }
    val applications: ApplicationRepository get() = roomApplications
    val reminders: Reminders by lazy { Reminders(RoomReminderStore(saved), stepNotice, reminderSchedule) }
    val outbox: Outbox by lazy { RoomOutbox(outgoing, api, roomApplications, scope, network, sendingSchedule) }
    private val profiles: ProfileRepository by lazy { ServerProfileRepository(api, roomApplications) }
    private val appResume by lazy { AppResume(looks, applications, outbox) }
    val account: Account by lazy {
        Account(sessions, api, profiles, google, outbox, applications, scope, appResume)
    }
    private val deletion by lazy { DataDeletion(profiles, applications, outbox, scope, sessions, account) }

    /** The app is open again, or there is a new session: a good moment for everything that waits. */
    fun resume() = appResume.resume()

    fun applicationsViewModel() = ApplicationsViewModel(applications, outbox)

    fun pasteViewModel(screen: Paste) = PasteViewModel(screen.key, screen.problem, outbox)

    fun sendingViewModel(screen: Sending) = SendingViewModel(screen.key, outbox)

    fun analysisViewModel(screen: Analysis) = AnalysisViewModel(screen.vacancyId, applications, network)

    fun signInViewModel() = SignInViewModel(account)

    fun profileViewModel() = ProfileViewModel(profiles, account, applications, outbox, deletion)

    fun criteriaViewModel() = CriteriaViewModel(profiles)

    fun cvViewModel() = CvViewModel(profiles)
}

package com.jobhunter2.app

import androidx.room3.RoomDatabase
import com.jobhunter2.app.account.Account
import com.jobhunter2.app.account.GoogleAccounts
import com.jobhunter2.app.account.SessionStore
import com.jobhunter2.app.account.SignInViewModel
import com.jobhunter2.app.analysis.AnalysisViewModel
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.applications.ApplicationsViewModel
import com.jobhunter2.app.navigation.Analysis
import com.jobhunter2.app.navigation.Paste
import com.jobhunter2.app.navigation.Sending
import com.jobhunter2.app.outbox.Outbox
import com.jobhunter2.app.paste.PasteViewModel
import com.jobhunter2.app.profile.CriteriaViewModel
import com.jobhunter2.app.profile.CvViewModel
import com.jobhunter2.app.profile.ProfileViewModel
import com.jobhunter2.app.reminders.Reminders
import com.jobhunter2.app.reminders.StepDay
import com.jobhunter2.app.reminders.StepNotice
import com.jobhunter2.app.sending.SendingViewModel
import com.jobhunter2.app.storage.AppDatabase
import com.jobhunter2.app.storage.ApplicationRepository
import com.jobhunter2.app.storage.DataDeletion
import com.jobhunter2.app.storage.clear
import com.jobhunter2.app.storage.readAgain
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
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
    private val isOnline: () -> Boolean,
    /** Asks the system to send what waits when there is a network, even if the app is closed. */
    scheduleSending: () -> Unit,
    /** See [Reminders]. */
    scheduleReminders: (List<StepDay>) -> Unit,
) {
    /** For work that must not stop together with a screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val api = JobHunterApi(serverUrl, sessions, engine)
    private val database by lazy { databaseBuilder.build() }
    private val looks = MutableStateFlow(0)
    private val saved by lazy { database.applications().readAgain(looks) }
    private val outgoing by lazy { database.outgoing().readAgain(looks) }
    val applications: ApplicationRepository by lazy {
        ApplicationRepository(saved, api, scope, scheduleSending)
            // Nothing changes a date without this object, so the reminders follow it from the start.
            .also { scope.launch { reminders.follow() } }
    }
    val reminders: Reminders by lazy { Reminders(saved, stepNotice, scheduleReminders) }
    val outbox: Outbox by lazy { Outbox(outgoing, api, applications, scope, isOnline, scheduleSending) }
    val account: Account by lazy {
        Account(
            sessions,
            api,
            google,
            outbox,
            applications,
            scope,
            clearTables = { database.clear() },
            onEntered = ::resume,
        )
    }
    private val deletion by lazy { DataDeletion(api, applications, outbox, scope, sessions, account::clearPhone) }

    /** The app is open again, or there is a new session: a good moment for everything that waits. */
    fun resume() {
        looks.update { it + 1 }
        applications.resume()
        outbox.resume()
    }

    fun applicationsViewModel() = ApplicationsViewModel(applications, outbox)

    fun pasteViewModel(screen: Paste) = PasteViewModel(screen.key, screen.problem, outbox)

    fun sendingViewModel(screen: Sending) = SendingViewModel(screen.key, outbox)

    fun analysisViewModel(screen: Analysis) = AnalysisViewModel(screen.vacancyId, api, applications, isOnline)

    fun signInViewModel() = SignInViewModel(account)

    fun profileViewModel(): ProfileViewModel {
        val vacancies = combine(applications.all, outbox.unsent) { saved, unsent -> saved.size + unsent.size }
        return ProfileViewModel(api, account, vacancies, deletion::deleteEverything)
    }

    fun criteriaViewModel() = CriteriaViewModel(api, applications::criteriaSaved)

    fun cvViewModel() = CvViewModel(api, applications::cvSaved)
}

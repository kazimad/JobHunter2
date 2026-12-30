package com.jobhunter2.app.di

import androidx.room3.RoomDatabase
import com.jobhunter2.app.data.storage.AppDatabase
import com.jobhunter2.app.domain.AppResume
import com.jobhunter2.app.domain.account.Account
import com.jobhunter2.app.domain.account.GoogleAccounts
import com.jobhunter2.app.domain.account.SessionStore
import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.domain.outbox.Network
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.outbox.SendingSchedule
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
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.createGraphFactory
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineScope

/** Everything of both apps that lives as long as the app, and a new ViewModel for every screen (ADR-045). [ClientBindings] says how. */
@DependencyGraph(AppScope::class, bindingContainers = [ClientBindings::class])
abstract class ClientGraph {
    /** For work that must not stop together with a screen. */
    abstract val scope: CoroutineScope
    abstract val sessions: SessionStore
    abstract val account: Account
    abstract val applications: ApplicationRepository
    abstract val outbox: Outbox
    abstract val reminders: Reminders
    abstract val appResume: AppResume

    abstract fun applicationsViewModel(): ApplicationsViewModel

    abstract fun signInViewModel(): SignInViewModel

    abstract fun profileViewModel(): ProfileViewModel

    abstract fun criteriaViewModel(): CriteriaViewModel

    abstract fun cvViewModel(): CvViewModel

    fun pasteViewModel(screen: Paste): PasteViewModel = pasteViewModels.create(screen.key, screen.problem)

    fun sendingViewModel(screen: Sending): SendingViewModel = sendingViewModels.create(screen.key)

    fun analysisViewModel(screen: Analysis): AnalysisViewModel = analysisViewModels.create(screen.vacancyId)

    internal abstract val pasteViewModels: PasteViewModel.Factory
    internal abstract val sendingViewModels: SendingViewModel.Factory
    internal abstract val analysisViewModels: AnalysisViewModel.Factory

    /** What every system does in its own way (ADR-038). */
    @DependencyGraph.Factory
    fun interface Factory {
        fun create(
            @Provides @ServerUrl serverUrl: String,
            @Provides engine: HttpClientEngine,
            @Provides sessions: SessionStore,
            @Provides databaseBuilder: RoomDatabase.Builder<AppDatabase>,
            @Provides google: GoogleAccounts,
            @Provides stepNotice: StepNotice,
            @Provides network: Network,
            @Provides sendingSchedule: SendingSchedule,
            @Provides reminderSchedule: ReminderSchedule,
        ): ClientGraph
    }
}

/** Only a module with the plugin of Metro can ask for it directly. */
fun clientGraphFactory(): ClientGraph.Factory = createGraphFactory()

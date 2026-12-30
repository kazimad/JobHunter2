package com.jobhunter2.ios

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.jobhunter2.api.Application
import com.jobhunter2.app.data.storage.AppDatabase
import com.jobhunter2.app.di.ClientGraph
import com.jobhunter2.app.di.clientGraphFactory
import com.jobhunter2.app.domain.account.GoogleAccounts
import com.jobhunter2.app.domain.applications.isStepAfterAWeek
import com.jobhunter2.app.domain.reminders.StepDay
import com.jobhunter2.app.domain.reminders.StepNotice
import com.jobhunter2.app.presentation.account.SignInViewModel
import com.jobhunter2.app.presentation.analysis.AnalysisViewModel
import com.jobhunter2.app.presentation.applications.ApplicationsViewModel
import com.jobhunter2.app.presentation.navigation.Analysis
import com.jobhunter2.app.presentation.navigation.Paste
import com.jobhunter2.app.presentation.navigation.Sending
import com.jobhunter2.app.presentation.paste.PasteProblem
import com.jobhunter2.app.presentation.paste.PasteViewModel
import com.jobhunter2.app.presentation.profile.CriteriaViewModel
import com.jobhunter2.app.presentation.profile.CvViewModel
import com.jobhunter2.app.presentation.profile.ProfileViewModel
import com.jobhunter2.app.presentation.sending.SendingViewModel
import com.jobhunter2.app.presentation.share.screenFor
import com.jobhunter2.ios.data.DeletionMark
import com.jobhunter2.ios.data.SessionVault
import com.jobhunter2.ios.data.VaultSessionStore
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey

/**
 * The common code for the app and for the window "Share". They are two processes, and each has its own [PhoneClient] over the same files.
 * Swift gives what only it can do. It can call these functions from any thread.
 */
class PhoneClient(
    serverUrl: String,
    /** The folder of the App Group. */
    groupFolder: String,
    /** The window "Share", and not the app. */
    isWindow: Boolean,
    vault: SessionVault,
    google: GoogleAccounts,
    stepNotice: StepNotice,
    isOnline: () -> Boolean,
    scheduleSending: () -> Unit,
    scheduleReminders: (List<StepDay>) -> Unit,
) {
    private val folder = "$groupFolder/Data"
    private val deletion = DeletionMark("$folder/deletion")
    private val sessions = VaultSessionStore(vault, deletion, isWindow)
    private val client: ClientGraph

    init {
        // The Keychain outlives the app. Without the folder this is the first start, and an old session is not of this app (AC-50).
        if (!NSFileManager.defaultManager.fileExistsAtPath(folder)) {
            vault.write(null)
            createFolder(folder)
        }
        client =
            clientGraphFactory().create(
                serverUrl = serverUrl,
                engine = quietEngine(),
                sessions = sessions,
                databaseBuilder =
                    Room.databaseBuilder<AppDatabase>("$folder/app.db").setDriver(BundledSQLiteDriver()),
                google = google,
                stepNotice = stepNotice,
                network = isOnline,
                sendingSchedule = scheduleSending,
                reminderSchedule = scheduleReminders,
            )
    }

    val isSignedIn: Flow<Boolean> get() = client.account.isSignedIn

    /** Whose data are on the phone. When it changes, no screen may show what it had. */
    val owner: Flow<String?> get() = client.account.owner

    suspend fun ownerNow(): String? = owner.first()

    suspend fun isSignedInNow(): Boolean = isSignedIn.first()

    /** Some application has a date of the next step. */
    val hasSteps: Flow<Boolean> get() = client.applications.hasSteps

    /** The app or the window is open again: the other process can have changed everything. */
    suspend fun resume() {
        sessions.lookAgain()
        client.appResume.resume()
        // iOS has shown the reminders by itself. Here they only get their mark, and the plan is made again.
        client.reminders.remind()
    }

    /** False when something is worth another try later (spec 002, FR-3). */
    suspend fun sendWaiting(): Boolean {
        val failure = client.applications.push()
        return client.outbox.sendAll() && (failure == null || failure.needsSignIn)
    }

    /** The app deletes everything now, so the window may not save anything (spec 004, AC-52). */
    val isDeletingElsewhere: Boolean get() = deletion.isOfAnother

    /** A new window "Share" can be in the process of the old one, and another person could have signed in between. */
    fun beginWindow() = sessions.forgetPerson()

    /** Saves what came through "Share" and sends it. */
    suspend fun share(text: String, key: String) {
        if (!isDeletingElsewhere) client.outbox.add(text, key)
    }

    suspend fun has(vacancyId: String): Boolean =
        client.applications
            .watch(vacancyId)
            .first() != null

    fun applications(): ApplicationsViewModel = client.applicationsViewModel()

    fun paste(key: String?, problem: PasteProblem?): PasteViewModel = client.pasteViewModel(Paste(key, problem))

    fun sending(key: String): SendingViewModel = client.sendingViewModel(Sending(key))

    fun analysis(vacancyId: String): AnalysisViewModel = client.analysisViewModel(Analysis(vacancyId))

    fun signIn(): SignInViewModel = client.signInViewModel()

    fun profile(): ProfileViewModel = client.profileViewModel()

    fun criteria(): CriteriaViewModel = client.criteriaViewModel()

    fun cv(): CvViewModel = client.cvViewModel()

    private companion object {
        /** Not in iCloud and not in a copy on a computer (spec 003, FR-28). */
        @OptIn(ExperimentalForeignApi::class)
        fun createFolder(path: String) {
            NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)
            NSURL.fileURLWithPath(path, isDirectory = true).setResourceValue(true, NSURLIsExcludedFromBackupKey, null)
        }

        /** An answer can hold a CV, so nothing of it stays in the files of the system: no cache and no cookies (ADR-024). */
        fun quietEngine() =
            Darwin.create {
                configureSession {
                    setURLCache(null)
                    setHTTPCookieStorage(null)
                }
            }
    }
}

/** The screen is gone. On Android the system does it. */
fun close(viewModel: ViewModel) =
    ViewModelStore().run {
        put("screen", viewModel)
        clear()
    }

/** The first screen after "Share": null means that the text goes to the server. */
fun shareProblem(text: String?): PasteProblem? = (screenFor(text, "") as? Paste)?.problem

val Application.isAfterAWeek: Boolean get() = isStepAfterAWeek

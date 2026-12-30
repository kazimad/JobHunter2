package com.jobhunter2.app.di

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.app.ACCOUNT
import com.jobhunter2.app.FakeGoogleAccounts
import com.jobhunter2.app.FakeSessionStore
import com.jobhunter2.app.data.storage.AppDatabase
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.reminders.StepNotice
import com.jobhunter2.app.presentation.navigation.Analysis
import com.jobhunter2.app.presentation.navigation.Paste
import com.jobhunter2.app.presentation.navigation.Sending
import com.jobhunter2.app.presentation.paste.PasteIntent
import com.jobhunter2.app.viewModelTest
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.flow.first
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Android builds the same container in its app, and the tests of its screens go through it. */
class ClientContainerTest {
    private var asked = 0
    private val container =
        ClientContainer(
            serverUrl = "https://server.example",
            engine = MockEngine { throw IOException("no network") },
            sessions = FakeSessionStore(),
            databaseBuilder = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver()),
            google = FakeGoogleAccounts(),
            stepNotice = NoNotice,
            network = { false },
            sendingSchedule = { asked++ },
            reminderSchedule = {},
        )

    @Test
    fun `a vacancy without a network waits on the phone and is in the list`() =
        viewModelTest {
            val paste = container.pasteViewModel(Paste())
            paste.onIntent(PasteIntent.Submit("Android developer"))
            val key = assertNotNull(paste.state.first { it.savedKey != null }.savedKey)

            val list = container.applicationsViewModel()
            val sections = assertNotNull(list.state.first { !it.sections.isNullOrEmpty() }.sections)
            assertEquals(listOf(key), sections.flatMap { it.rows }.map { it.key })
            assertEquals(1, asked)
        }

    @Test
    fun `every screen gets its state`() =
        viewModelTest {
            assertEquals(
                null,
                container
                    .signInViewModel()
                    .state.value.entered,
            )
            assertEquals(
                null,
                container
                    .sendingViewModel(Sending("key"))
                    .state.value.vacancyId,
            )
            assertEquals(
                null,
                container
                    .analysisViewModel(Analysis(ACCOUNT))
                    .state.value.vacancy,
            )
            assertEquals(
                false,
                container
                    .criteriaViewModel()
                    .state.value.isLoaded,
            )
            assertEquals(
                false,
                container
                    .cvViewModel()
                    .state.value.isLoaded,
            )
            assertEquals(
                true,
                container
                    .profileViewModel()
                    .state
                    .first { it.isSignedIn == true }
                    .isSignedIn,
            )
            assertEquals(ApiFailure.ServerSilent, container.applications.refresh())
        }

    private object NoNotice : StepNotice {
        override fun show(steps: List<ApplicationSummary>) = Unit

        override fun keep(steps: List<ApplicationSummary>) = Unit
    }
}

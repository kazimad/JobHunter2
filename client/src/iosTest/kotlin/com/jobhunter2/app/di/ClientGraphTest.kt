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
import com.jobhunter2.app.presentation.paste.PasteProblem
import com.jobhunter2.app.viewModelTest
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.time.Duration.Companion.seconds

/** Android makes the same graph in its app, and the tests of its screens go through it. */
class ClientGraphTest {
    private var asked = 0
    private val plans = MutableStateFlow(0)
    private val graph = newGraph()

    private fun newGraph() =
        clientGraphFactory().create(
            serverUrl = "https://server.example",
            engine = MockEngine { throw IOException("no network") },
            sessions = FakeSessionStore(),
            databaseBuilder = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver()),
            google = FakeGoogleAccounts(),
            stepNotice = NoNotice,
            network = { false },
            sendingSchedule = { asked++ },
            reminderSchedule = { plans.value++ },
        )

    @Test
    fun `a vacancy without a network waits on the phone and is in the list`() =
        viewModelTest {
            val paste = graph.pasteViewModel(Paste())
            paste.onIntent(PasteIntent.Submit("Android developer"))
            val key = assertNotNull(paste.state.first { it.savedKey != null }.savedKey)

            val list = graph.applicationsViewModel()
            val sections = assertNotNull(list.state.first { !it.sections.isNullOrEmpty() }.sections)
            assertEquals(listOf(key), sections.flatMap { it.rows }.map { it.key })
            assertEquals(1, asked)
        }

    @Test
    fun `every screen gets its state`() =
        viewModelTest {
            assertEquals(
                null,
                graph
                    .signInViewModel()
                    .state.value.entered,
            )
            assertEquals(
                null,
                graph
                    .sendingViewModel(Sending("key"))
                    .state.value.vacancyId,
            )
            assertEquals(
                null,
                graph
                    .analysisViewModel(Analysis(ACCOUNT))
                    .state.value.vacancy,
            )
            assertEquals(
                false,
                graph
                    .criteriaViewModel()
                    .state.value.isLoaded,
            )
            assertEquals(
                false,
                graph
                    .cvViewModel()
                    .state.value.isLoaded,
            )
            assertEquals(
                true,
                graph
                    .profileViewModel()
                    .state
                    .first { it.isSignedIn == true }
                    .isSignedIn,
            )
            assertEquals(ApiFailure.ServerSilent, graph.applications.refresh())
        }

    @Test
    fun `a screen gets its parameters`() =
        viewModelTest {
            val state = graph.pasteViewModel(Paste(problem = PasteProblem.NOTHING_SHARED)).state.value
            assertEquals(PasteProblem.NOTHING_SHARED, state.problem)
        }

    @Test
    fun `an object is one for a graph and a screen is always new`() =
        viewModelTest {
            assertSame(graph.outbox, graph.outbox)
            assertSame(graph.applications, graph.applications)
            assertNotSame(graph.outbox, newGraph().outbox)
            assertNotSame(graph.cvViewModel(), graph.cvViewModel())
        }

    /** Swift can ask from any thread. */
    @Test
    fun `many threads get the same object`() =
        runBlocking {
            repeat(200) {
                val graph = newGraph()
                val all = List(8) { async(Dispatchers.Default) { graph.account } }.awaitAll()
                assertEquals(1, all.distinct().size)
            }
        }

    /** Nobody asks for [ClientGraph.reminders] here. Without it a new date would never come to the system. */
    @Test
    fun `the list alone starts the reminders`() =
        runBlocking {
            newGraph().applicationsViewModel()
            withTimeout(5.seconds) { plans.first { it > 0 } }
            Unit
        }

    private object NoNotice : StepNotice {
        override fun show(steps: List<ApplicationSummary>) = Unit

        override fun keep(steps: List<ApplicationSummary>) = Unit
    }
}

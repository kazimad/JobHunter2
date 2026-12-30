package com.jobhunter2.app.di

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.app.FakeSessionStore
import com.jobhunter2.app.reminders.StepNotice
import com.jobhunter2.app.storage.AppDatabase
import com.jobhunter2.app.viewModelTest
import dev.zacsweers.metro.createGraphFactory
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.CoroutineScope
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
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.time.Duration.Companion.seconds

class ClientGraphTest {
    private val plans = MutableStateFlow(0)

    private fun graph(scope: CoroutineScope = CoroutineScope(Dispatchers.Default)) =
        createGraphFactory<ClientGraph.Factory>().create(
            serverUrl = "https://server.example",
            engine = MockEngine { throw IOException("no network") },
            sessions = FakeSessionStore(),
            databaseBuilder = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver()),
            scope = scope,
            looks = MutableStateFlow(0),
            network = { false },
            sending = {},
            stepNotice = NoNotice,
            reminders = { plans.value++ },
        )

    @Test
    fun `a scoped object is one for a graph and another for the next graph`() {
        val graph = graph()
        assertSame(graph.outbox, graph.outbox)
        assertSame(graph.applications, graph.applications)
        assertNotSame(graph.outbox, graph().outbox)
    }

    @Test
    fun `the list alone starts the reminders`() =
        runBlocking {
            graph().applicationsViewModel()
            withTimeout(5.seconds) { plans.first { it > 0 } }
            Unit
        }

    /** Swift can ask from any thread. */
    @Test
    fun `many threads get the same object`() =
        runBlocking {
            repeat(200) {
                val graph = graph()
                val all = List(8) { async(Dispatchers.Default) { graph.api } }.awaitAll()
                assertEquals(1, all.distinct().size)
            }
        }

    @Test
    fun `a parameter of the screen goes into its ViewModel`() =
        viewModelTest {
            val graph = graph()
            assertNotSame(graph.analysisViewModel.create("v1"), graph.analysisViewModel.create("v1"))
            assertEquals(
                null,
                graph.sendingViewModel
                    .create("key")
                    .state.value.status,
            )
        }

    private object NoNotice : StepNotice {
        override fun show(steps: List<ApplicationSummary>) = Unit

        override fun keep(steps: List<ApplicationSummary>) = Unit
    }
}

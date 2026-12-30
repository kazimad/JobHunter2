package com.jobhunter2.ios

import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.app.domain.account.GoogleAccounts
import com.jobhunter2.app.domain.account.GoogleAnswer
import com.jobhunter2.app.domain.reminders.StepNotice
import com.jobhunter2.app.presentation.applications.ApplicationsState
import com.jobhunter2.ios.data.FakeVault
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** The app and the window "Share" over the same files. Here they are in one process, but each has its own database, as in the real life. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalForeignApi::class)
class PhoneClientTest {
    private val folder = NSTemporaryDirectory() + NSUUID().UUIDString
    private val vault = FakeVault()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        NSFileManager.defaultManager.removeItemAtPath(folder, null)
    }

    @Test
    fun `ac50 the first start after an installation wipes the old session`() {
        vault.value = "session\nanna"
        client()
        assertNull(vault.value)
        vault.value = "session\nanna"
        client()
        assertEquals("session\nanna", vault.value)
    }

    @Test
    fun `ac45 the files are not in a backup`() {
        client()
        val values =
            NSURL
                .fileURLWithPath("$folder/Data")
                .resourceValuesForKeys(listOf(NSURLIsExcludedFromBackupKey), null)
        assertTrue((values?.get(NSURLIsExcludedFromBackupKey) as NSNumber).boolValue)
    }

    @Test
    fun `ac46 the app shows what the window has saved`() =
        test {
            val app = client()
            val window = client(isWindow = true)
            val list = app.applications()
            list.state.first { it.sections != null }
            window.share("a vacancy", "key")
            app.resume()
            list.state.first { state -> state.keys == listOf("key") }
        }

    @Test
    fun `two processes write at the same time and nothing is lost`() =
        test {
            val clients = listOf(client(), client(isWindow = true))
            clients
                .flatMap { client ->
                    List(30) { async(Dispatchers.IO) { client.share("a vacancy", NSUUID().UUIDString) } }
                }.awaitAll()
            val list = client().applications()
            list.state.first { it.keys.size == 60 }
        }

    @Test
    fun `ac52 the window saves nothing while the app deletes everything`() =
        test {
            val window = client(isWindow = true)
            NSFileManager.defaultManager.createFileAtPath("$folder/Data/deletion", null, null)
            assertTrue(window.isDeletingElsewhere)
            window.share("a vacancy", "key")
            NSFileManager.defaultManager.removeItemAtPath("$folder/Data/deletion", null)
            assertFalse(window.isDeletingElsewhere)
            val state = client().applications().state
            assertEquals(emptyList(), state.first { it.sections != null }.keys)
        }

    private val ApplicationsState.keys
        get() = sections.orEmpty().flatMap { it.rows }.map { it.key }

    /** Real files and real threads, so real time. */
    private fun test(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) =
        runBlocking { withContext(Dispatchers.Default) { withTimeout(20.seconds) { block() } } }

    private fun client(isWindow: Boolean = false) =
        PhoneClient(
            serverUrl = "http://127.0.0.1:9",
            groupFolder = folder,
            isWindow = isWindow,
            vault = vault,
            google = NoGoogle,
            stepNotice = NoNotice,
            isOnline = { false },
            scheduleSending = {},
            scheduleReminders = {},
        )

    private object NoGoogle : GoogleAccounts {
        override suspend fun ask(nonce: String) = GoogleAnswer.Closed

        override suspend fun forget() = Unit
    }

    private object NoNotice : StepNotice {
        override fun show(steps: List<ApplicationSummary>) = Unit

        override fun keep(steps: List<ApplicationSummary>) = Unit
    }
}

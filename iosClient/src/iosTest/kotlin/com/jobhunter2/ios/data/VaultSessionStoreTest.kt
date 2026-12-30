package com.jobhunter2.ios.data

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.dateByAddingTimeInterval
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FakeVault : SessionVault {
    var value: String? = null

    override fun read() = value

    override fun write(value: String?) {
        this.value = value
    }
}

@OptIn(ExperimentalForeignApi::class)
class VaultSessionStoreTest {
    private val vault = FakeVault()
    private val path = NSTemporaryDirectory() + NSUUID().UUIDString
    private val files = NSFileManager.defaultManager
    private val app = VaultSessionStore(vault, DeletionMark(path))
    private val window = VaultSessionStore(vault, DeletionMark(path), isWindow = true)

    @AfterTest
    fun tearDown() {
        files.removeItemAtPath(path, null)
    }

    @Test
    fun `the session and its owner are one value`() =
        runTest {
            app.save("session", "anna")
            assertEquals("session\nanna", vault.value)
            assertEquals("session", app.session.first())
            app.deleteSession()
            assertNull(app.session.first())
            assertEquals("anna", app.owner.first())
            app.clear()
            assertNull(vault.value)
            assertNull(app.owner.first())
        }

    @Test
    fun `something else in the vault is not a session`() =
        runTest {
            vault.value = "something"
            assertNull(app.session.first())
            assertNull(app.owner.first())
        }

    @Test
    fun `ac35 the window has no session when another person has come`() =
        runTest {
            app.save("session", "anna")
            assertEquals("session", window.session.first())
            app.save("another", "boris")
            assertNull(window.session.first())
            assertEquals("another", app.session.first())
            // The next window is for the new person.
            window.forgetPerson()
            assertEquals("another", window.session.first())
        }

    @Test
    fun `the window keeps working after a new session of the same person`() =
        runTest {
            app.save("session", "anna")
            window.session.first()
            app.save("fresh", "anna")
            assertEquals("fresh", window.session.first())
        }

    @Test
    fun `ac52 nothing is sent while another process deletes everything`() =
        runTest {
            app.save("session", "anna")
            app.alone {
                // The deletion itself needs the session.
                assertEquals("session", app.session.first())
                assertNull(window.session.first())
            }
            assertEquals("session", window.session.first())
        }

    @Test
    fun `a deletion that was cut off is over in a minute`() {
        files.createFileAtPath(path, null, null)
        assertTrue(DeletionMark(path).isOfAnother)
        val time = NSDate().dateByAddingTimeInterval(-61.0)
        files.setAttributes(mapOf(NSFileModificationDate to time), ofItemAtPath = path, error = null)
        assertFalse(DeletionMark(path).isOfAnother)
    }
}

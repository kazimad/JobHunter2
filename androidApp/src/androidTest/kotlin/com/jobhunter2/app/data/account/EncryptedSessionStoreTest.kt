package com.jobhunter2.app.data.account

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.io.File
import java.security.KeyStore
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Spec 005, FR-8, FR-17 and FR-30. Needs the real Keystore, so it runs on a phone. */
class EncryptedSessionStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")
    private val cipher = KeystoreCipher()
    private val store = EncryptedSessionStore(PreferenceDataStoreFactory.create { file }, cipher)

    @After
    fun deleteFile() {
        file.delete()
    }

    @Test
    fun sessionIsReadBackAndIsNotInTheFile() =
        runBlocking {
            assertNull(store.session.first())
            assertNull(store.owner.first())
            store.save(SESSION, "a1")
            assertEquals(SESSION to "a1", store.session.first() to store.owner.first())
            val content = file.readBytes().decodeToString()
            assertFalse(SESSION in content || "7f3a" in content)
        }

    @Test
    fun theOwnerStaysUntilEverythingIsDeleted() =
        runBlocking {
            store.save(SESSION, "a1")
            val size = file.length()
            store.deleteSession()
            assertEquals(null to "a1", store.session.first() to store.owner.first())
            // Not only marked as deleted (spec 004, AC-26).
            assertTrue(file.length() < size)
            store.clear()
            assertNull(store.owner.first())
            assertEquals(0, file.length())
        }

    @Test
    fun sameSessionLooksDifferentEveryTime() =
        assertFalse(cipher.encrypt(SESSION).contentEquals(cipher.encrypt(SESSION)))

    @Test
    fun damagedDataIsNoSession() {
        val encrypted = cipher.encrypt(SESSION)
        encrypted[encrypted.lastIndex] = (encrypted.last() + 1).toByte()
        assertNull(cipher.decrypt(encrypted))
        assertNull(cipher.decrypt(ByteArray(3)))
        assertNull(cipher.decrypt(ByteArray(0)))
    }

    @Test
    fun lostKeyIsNoSessionAndANewOneCanBeSaved() =
        runBlocking {
            store.save(SESSION, "a1")
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("access_token")
            val copy = EncryptedSessionStore(PreferenceDataStoreFactory.create { copyOfFile() }, cipher)
            assertEquals(null to "a1", copy.session.first() to copy.owner.first())
            store.save("another", "a1")
            assertEquals("another", store.session.first())
        }

    /** AC-32: the file of the app before the sign-in. */
    @Test
    fun theOldPersonalTokenIsDeleted() =
        runBlocking {
            val old = File(context.cacheDir, "old-${file.name}")
            val scope = CoroutineScope(Dispatchers.IO + Job())
            PreferenceDataStoreFactory.create(scope = scope) { old }.edit { it[stringPreferencesKey("token")] = "old" }
            assertTrue("token" in old.readBytes().decodeToString())
            // Two stores cannot share one file, so the first one has to end.
            scope.coroutineContext.job.cancelAndJoin()
            val new = PreferenceDataStoreFactory.create(migrations = listOf(DropPersonalToken)) { old }
            assertNull(EncryptedSessionStore(new, cipher).session.first())
            assertFalse("token" in old.readBytes().decodeToString())
            old.delete()
            Unit
        }

    /** Two stores cannot share one file. */
    private fun copyOfFile() = file.copyTo(File(context.cacheDir, "copy-${file.name}"))

    private companion object {
        const val SESSION = "0123456789abcdef0123456789ab7f3a"
    }
}

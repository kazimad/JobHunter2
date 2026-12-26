package com.jobhunter2.app.connection

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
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

/** Spec 004, FR-19. Needs the real Keystore, so it runs on a phone. */
class EncryptedTokenStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")
    private val cipher = KeystoreCipher()
    private val store = EncryptedTokenStore(PreferenceDataStoreFactory.create { file }, cipher)

    @After
    fun deleteFile() {
        file.delete()
    }

    @Test
    fun tokenIsReadBackAndIsNotInTheFile() =
        runBlocking {
            assertNull(store.token.first())
            store.save(TOKEN)
            assertEquals(TOKEN, store.token.first())
            val content = file.readBytes().decodeToString()
            assertFalse(TOKEN in content || "7f3a" in content)
        }

    /** AC-26. */
    @Test
    fun deletedTokenLeavesTheFile() =
        runBlocking {
            store.save(TOKEN)
            val size = file.length()
            store.delete()
            assertNull(store.token.first())
            assertTrue(file.length() < size)
        }

    @Test
    fun sameTokenLooksDifferentEveryTime() = assertFalse(cipher.encrypt(TOKEN).contentEquals(cipher.encrypt(TOKEN)))

    @Test
    fun damagedDataIsNoToken() {
        val encrypted = cipher.encrypt(TOKEN)
        encrypted[encrypted.lastIndex] = (encrypted.last() + 1).toByte()
        assertNull(cipher.decrypt(encrypted))
        assertNull(cipher.decrypt(ByteArray(3)))
        assertNull(cipher.decrypt(ByteArray(0)))
    }

    @Test
    fun lostKeyIsNoTokenAndANewOneCanBeSaved() =
        runBlocking {
            store.save(TOKEN)
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("access_token")
            assertNull(EncryptedTokenStore(PreferenceDataStoreFactory.create { copyOfFile() }, cipher).token.first())
            store.save("another")
            assertEquals("another", store.token.first())
        }

    /** Two stores cannot share one file. */
    private fun copyOfFile() = file.copyTo(File(context.cacheDir, "copy-${file.name}"))

    private companion object {
        const val TOKEN = "0123456789abcdef0123456789ab7f3a"
    }
}

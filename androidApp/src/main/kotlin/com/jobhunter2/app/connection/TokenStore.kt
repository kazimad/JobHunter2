package com.jobhunter2.app.connection

import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** The personal token of the owner until the user login appears (spec 004, FR-18…FR-20). */
interface TokenStore {
    /** Null when there is no token, or when it cannot be read any more. */
    val token: Flow<String?>

    suspend fun save(token: String)

    suspend fun delete()
}

/** Only the encrypted token reaches the disk (spec 004, FR-19). */
class EncryptedTokenStore(
    private val store: DataStore<Preferences>,
    private val cipher: TokenCipher,
) : TokenStore {
    override val token: Flow<String?> =
        store.data
            .map { it[TOKEN] }
            .distinctUntilChanged()
            .map { saved -> saved?.let { cipher.decrypt(Base64.decode(it, Base64.NO_WRAP)) } }
            .flowOn(Dispatchers.IO)

    override suspend fun save(token: String) {
        val encrypted = withContext(Dispatchers.IO) { Base64.encodeToString(cipher.encrypt(token), Base64.NO_WRAP) }
        store.edit { it[TOKEN] = encrypted }
    }

    override suspend fun delete() {
        store.edit { it.remove(TOKEN) }
    }

    private companion object {
        val TOKEN = stringPreferencesKey("token")
    }
}

package com.jobhunter2.app.account

import android.util.Base64
import androidx.datastore.core.DataMigration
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

/** The session of this phone, and whose data are here (spec 005, FR-8 and FR-17). */
interface SessionStore {
    /** Null when nobody has signed in, or when it cannot be read any more. The server can have closed it already. */
    val session: Flow<String?>

    /** The account that owns the data on the phone. It stays when the session is lost. Null when nobody has signed in yet. */
    val owner: Flow<String?>

    suspend fun save(session: String, owner: String)

    suspend fun deleteSession()

    /** The owner too: the next person can be anybody. */
    suspend fun clear()
}

/** Only the encrypted session reaches the disk (FR-8). The number of the account is not a secret. */
class EncryptedSessionStore(
    private val store: DataStore<Preferences>,
    private val cipher: SessionCipher,
) : SessionStore {
    override val session: Flow<String?> =
        store.data
            .map { it[SESSION] }
            .distinctUntilChanged()
            .map { saved -> saved?.let { cipher.decrypt(Base64.decode(it, Base64.NO_WRAP)) } }
            .flowOn(Dispatchers.IO)

    override val owner: Flow<String?> = store.data.map { it[OWNER] }.distinctUntilChanged()

    override suspend fun save(session: String, owner: String) {
        val encrypted = withContext(Dispatchers.IO) { Base64.encodeToString(cipher.encrypt(session), Base64.NO_WRAP) }
        store.edit {
            it[SESSION] = encrypted
            it[OWNER] = owner
        }
    }

    override suspend fun deleteSession() {
        store.edit { it -= SESSION }
    }

    override suspend fun clear() {
        store.edit { it.clear() }
    }

    private companion object {
        val SESSION = stringPreferencesKey("session")
        val OWNER = stringPreferencesKey("account_id")
    }
}

/** An old version of the app kept a personal token here. No server takes it any more (FR-30). */
object DropPersonalToken : DataMigration<Preferences> {
    private val TOKEN = stringPreferencesKey("token")

    override suspend fun shouldMigrate(currentData: Preferences) = TOKEN in currentData

    override suspend fun migrate(currentData: Preferences) =
        currentData.toMutablePreferences().apply { this -= TOKEN }.toPreferences()

    override suspend fun cleanUp() = Unit
}

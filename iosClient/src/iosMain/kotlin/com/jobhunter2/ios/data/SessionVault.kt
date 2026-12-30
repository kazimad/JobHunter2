package com.jobhunter2.ios.data

import com.jobhunter2.app.domain.account.SessionStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlin.concurrent.Volatile

/** The Keychain. It is one for the app and for the window "Share", and it lives longer than the app (spec 004, section 9). */
interface SessionVault {
    /** Null when there is nothing, or when the phone cannot read it now. */
    fun read(): String?

    /** Null deletes. */
    fun write(value: String?)
}

/**
 * The session and its owner are one value: they never get apart. Every request reads the Keychain again, because the other process can have
 * changed it in the meantime (spec 005, FR-17).
 */
internal class VaultSessionStore(
    private val vault: SessionVault,
    private val deletion: DeletionMark,
    /** The window "Share" works for one person only. The app lets another one in. */
    private val isWindow: Boolean = false,
) : SessionStore {
    private val looks = MutableStateFlow(0)

    /** Only for the window: whose data it shows. */
    @Volatile
    private var person: String? = null

    override val session: Flow<String?> =
        looks.map { sessionNow() }.distinctUntilChanged()

    override val owner: Flow<String?> = looks.map { read()?.owner }.distinctUntilChanged()

    override suspend fun save(session: String, owner: String) = write(Entry(session, owner))

    override suspend fun deleteSession() = write(read()?.copy(session = null))

    override suspend fun clear() = write(null)

    override suspend fun <T> alone(block: suspend () -> T): T = deletion.around(block)

    /** The other process can have changed it. */
    fun lookAgain() = looks.update { it + 1 }

    fun forgetPerson() {
        person = null
        lookAgain()
    }

    private fun sessionNow(): String? {
        val entry = read()
        if (deletion.isOfAnother) return null
        if (isWindow) {
            if (person == null) person = entry?.owner
            // What this window has must not go to the account of another person.
            if (entry?.owner != person) return null
        }
        return entry?.session
    }

    private fun write(entry: Entry?) {
        vault.write(entry?.run { "${session.orEmpty()}\n$owner" })
        lookAgain()
    }

    /** A session and an account have no spaces and no new lines. */
    private fun read(): Entry? {
        val parts = vault.read()?.split('\n')?.takeIf { it.size == 2 } ?: return null
        return Entry(parts[0].ifEmpty { null }, parts[1])
    }

    private data class Entry(
        val session: String?,
        val owner: String,
    )
}

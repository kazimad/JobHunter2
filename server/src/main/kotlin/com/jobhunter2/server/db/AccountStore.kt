package com.jobhunter2.server.db

import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.ResultSet
import java.util.UUID
import kotlin.io.encoding.Base64
import kotlin.time.Instant

/** The secret that a phone sends with every request (spec 005, FR-8). The database knows only its [hash]. */
class SessionKey(
    val value: String,
) {
    internal val hash: ByteArray
        get() = MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray())

    /** Not a data class: its `toString` would print the key. */
    override fun toString() = "SessionKey"

    companion object {
        fun random() = SessionKey(randomText())
    }
}

/** 256 random bits: nobody can guess them. Good for a header and for JSON. */
internal fun randomText(): String =
    Base64.UrlSafe
        .withPadding(Base64.PaddingOption.ABSENT)
        .encode(ByteArray(32).also(SecureRandom()::nextBytes))

/** A new session. The key is shown only once. */
class OpenedSession(
    val key: SessionKey,
    val account: UUID,
)

/** [account] is null when the data were deleted from this session (FR-23). */
data class FoundSession(
    val account: UUID?,
)

data class StoredAccount(
    val id: UUID,
    val createdAt: Instant,
)

/** People and their sessions (spec 005). */
class AccountStore(
    private val database: Database,
) {
    /**
     * Finds the account of this person or creates it, and opens a session.
     * The first person gets the data that were there before the sign-in appeared (FR-28).
     */
    suspend fun signIn(googleSub: String): OpenedSession =
        database.transaction { connection ->
            val account =
                connection.queryOne("select id from accounts where google_sub = ?", googleSub, read = ::readId)
                    ?: connection.queryOne(
                        "update accounts set google_sub = ? where google_sub is null returning id",
                        googleSub,
                        read = ::readId,
                    )
                    // The same person can sign in on two phones at once.
                    ?: connection.queryOne(
                        """
                        insert into accounts (google_sub) values (?)
                        on conflict (google_sub) do update set google_sub = excluded.google_sub
                        returning id
                        """,
                        googleSub,
                        read = ::readId,
                    )!!
            connection.open(account)
        }

    /** Null when there is no such session or its time is over. Otherwise its time begins anew (FR-10). */
    suspend fun find(key: SessionKey): FoundSession? =
        database.transaction { connection ->
            val (session, isStale) =
                connection.queryOne(
                    """
                    select account_id, last_used_at < now() - interval '1 minute' as is_stale
                    from sessions where hash = ? and $IS_OPEN
                    """,
                    key.hash,
                ) { FoundSession(it.getObject("account_id", UUID::class.java)) to it.getBoolean("is_stale") }
                    ?: return@transaction null
            // The app asks about a running analysis several times a minute. That needs no writing.
            if (isStale) connection.update("update sessions set last_used_at = now() where hash = ?", key.hash)
            session
        }

    suspend fun signOut(key: SessionKey) {
        database.transaction { it.update("delete from sessions where hash = ?", key.hash) }
    }

    /**
     * Deletes everything about the person (FR-23). Only the journal of the LLM stays, without the person and the vacancies:
     * the common limit needs the prices (spec 004, FR-24). An analysis that runs now finds no vacancy and saves only its price.
     */
    suspend fun delete(account: UUID, key: SessionKey) {
        database.transaction { connection ->
            // Everybody else takes the account before a vacancy too, so nobody waits for each other.
            connection.query("select 1 from accounts where id = ? for update", account) { }
            connection.update(
                "update sessions set account_id = null, ends_at = now() + interval '1 day' where hash = ?",
                key.hash,
            )
            connection.update("delete from accounts where id = ?", account)
        }
    }

    /**
     * Sessions whose time is over. The one of a deletion must not stay longer than a day (FR-23). It never waits for another
     * transaction, so it cannot stop one: the next time takes the rest.
     */
    suspend fun deleteEndedSessions(): Int =
        database.transaction {
            it.update(
                """
                delete from sessions where hash in
                    (select hash from sessions where not ($IS_OPEN) for update skip locked)
                """,
            )
        }

    /** For the command on the server (FR-12). Returns how many sessions were closed. */
    suspend fun closeAllSessions(): Int =
        database.transaction { it.update("delete from sessions where account_id is not null") }

    /** For the command on the server (FR-13). Null when there is no such account. */
    suspend fun openForAnHour(account: UUID): OpenedSession? =
        database.transaction { connection ->
            connection
                .queryOne("select id from accounts where id = ? for key share", account, read = ::readId)
                ?.let { connection.open(it, endsIn = "1 hour") }
        }

    /** The oldest first. */
    suspend fun all(): List<StoredAccount> =
        database.transaction { connection ->
            connection.query("select id, created_at from accounts order by id") {
                StoredAccount(it.getUuid("id"), it.getInstant("created_at")!!)
            }
        }

    /** An account without a person, for a new database. The first person who signs in gets it. */
    suspend fun createWithoutPerson(): UUID =
        database.transaction { it.queryOne("insert into accounts default values returning id", read = ::readId)!! }

    private fun Connection.open(account: UUID, endsIn: String? = null): OpenedSession {
        val key = SessionKey.random()
        update(
            "insert into sessions (hash, account_id, ends_at) values (?, ?, now() + ?::interval)",
            key.hash,
            account,
            endsIn,
        )
        return OpenedSession(key, account)
    }

    private fun readId(row: ResultSet) = row.getUuid("id")

    private companion object {
        /** FR-10. */
        const val IS_OPEN = "last_used_at > now() - interval '90 days' and (ends_at is null or ends_at > now())"
    }
}

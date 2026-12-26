package com.jobhunter2.server

import com.jobhunter2.api.ErrorCode
import com.jobhunter2.server.db.FoundSession
import com.jobhunter2.server.db.SessionKey
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.util.AttributeKey
import java.util.UUID

/** A hosting service asks it whether the server is alive. */
internal const val HEALTH = "/health"
internal const val SIGN_IN = "/sign-in"
internal const val SIGN_IN_NONCE = "/sign-in/nonce"
internal const val PROFILE = "/profile"

/** Every other address is closed, also one that nobody has thought about (ADR-015). */
internal val OPEN_ADDRESSES = setOf(HEALTH, SIGN_IN, SIGN_IN_NONCE)

/** The person behind a request. */
class Caller(
    val account: UUID,
    val session: SessionKey,
)

private val CALLER = AttributeKey<Caller>("Caller")

internal val ApplicationCall.caller: Caller get() = attributes[CALLER]

/** Whose data this request reads and changes. */
internal val ApplicationCall.account: UUID get() = caller.account

/**
 * Stands in front of all routes, so a new route is closed too (spec 005, FR-9). The body of a refused request is not read.
 * [findSession] returns null for a session that is not open.
 */
internal fun Application.requireSession(findSession: suspend (SessionKey) -> FoundSession?) {
    install(
        createApplicationPlugin("RequireSession") {
            onCall { call ->
                val path = call.request.path()
                if (path in OPEN_ADDRESSES) return@onCall
                val key = readKey(call.request.header(HttpHeaders.Authorization))
                val session = key?.let { findSession(it) } ?: throw ApiException(ErrorCode.UNAUTHORIZED)
                val account = session.account
                when {
                    account != null -> call.attributes.put(CALLER, Caller(account, key))

                    // The data were deleted from this session, but the app has not heard the answer (FR-23).
                    path == PROFILE && call.request.httpMethod == HttpMethod.Delete ->
                        call.respond(HttpStatusCode.NoContent)

                    else -> throw ApiException(ErrorCode.UNAUTHORIZED)
                }
            }
        },
    )
}

/** [authorization] is the whole header: `Bearer <session>`. */
private fun readKey(authorization: String?): SessionKey? {
    val (scheme, value) = authorization?.split(' ', limit = 2)?.takeIf { it.size == 2 } ?: return null
    return SessionKey(value.trim()).takeIf { scheme.equals("Bearer", ignoreCase = true) }
}

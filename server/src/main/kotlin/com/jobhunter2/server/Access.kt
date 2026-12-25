package com.jobhunter2.server

import com.jobhunter2.api.ErrorCode
import io.ktor.http.HttpHeaders
import io.ktor.server.application.Application
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.request.header
import io.ktor.server.request.path
import java.security.MessageDigest

/** The only open address: a hosting service asks it whether the server is alive. */
internal const val HEALTH = "/health"

/** The personal token of the owner until the user login appears (FR-19, T33). Only its hash is kept. */
class AccessToken(
    value: String,
) {
    private val hash = hash(value)

    /** [authorization] is the whole header: `Bearer <token>`. Hashes have one length, so the time tells nothing. */
    fun matches(authorization: String?): Boolean {
        val (scheme, value) = authorization?.split(' ', limit = 2)?.takeIf { it.size == 2 } ?: return false
        return scheme.equals("Bearer", ignoreCase = true) && MessageDigest.isEqual(hash, hash(value.trim()))
    }

    private fun hash(value: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray())
}

/** Stands in front of all routes, so a new route is closed too. The body of a refused request is not read. */
internal fun Application.requireToken(token: AccessToken) {
    install(
        createApplicationPlugin("RequireToken") {
            onCall { call ->
                val isOpen = call.request.path() == HEALTH
                if (!isOpen && !token.matches(call.request.header(HttpHeaders.Authorization))) {
                    throw ApiException(ErrorCode.UNAUTHORIZED)
                }
            }
        },
    )
}

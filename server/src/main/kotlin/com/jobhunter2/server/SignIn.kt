package com.jobhunter2.server

import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.SignInNonce
import com.jobhunter2.api.SignInRequest
import com.jobhunter2.api.SignedIn
import com.jobhunter2.server.db.AccountStore
import com.jobhunter2.server.db.randomText
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import java.util.Locale
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The addresses that the owner of the server lets in (spec 005, FR-4). They are private, so nothing prints them. */
class Invited(
    emails: Collection<String>,
) {
    private val emails = emails.map(::normal).toSet()

    operator fun contains(email: String) = normal(email) in emails

    override fun toString() = "Invited"

    private fun normal(email: String) = email.trim().lowercase(Locale.ROOT)
}

/**
 * Numbers that are good for one sign-in, so a stolen token of Google is useless (FR-3).
 * They live in the memory: after a restart the app asks for a new one. [MAX_REQUESTS] keeps their number small.
 */
class Nonces(
    private val time: TimeSource = TimeSource.Monotonic,
) {
    private val issued = HashMap<String, TimeMark>()

    @Synchronized
    fun create(): String {
        issued.values.removeIf(::isOld)
        return randomText().also { issued[it] = time.markNow() }
    }

    /** True only once for every number. */
    @Synchronized
    fun use(nonce: String): Boolean = issued.remove(nonce)?.let { !isOld(it) } ?: false

    private fun isOld(created: TimeMark) = created.elapsedNow() > LIFETIME

    private companion object {
        val LIFETIME = 10.minutes
    }
}

/** Everything that decides who comes in. */
class SignIn(
    private val google: GoogleTokens,
    private val invited: Invited,
    private val accounts: AccountStore,
    val nonces: Nonces = Nonces(),
) {
    suspend fun signIn(idToken: String): SignedIn {
        val person = google.read(idToken)
        if (person?.nonce == null || !nonces.use(person.nonce)) throw ApiException(ErrorCode.UNAUTHORIZED)
        if (person.confirmedEmail == null ||
            person.confirmedEmail !in invited
        ) {
            throw ApiException(ErrorCode.NOT_INVITED)
        }
        val session = accounts.signIn(person.sub)
        return SignedIn(session.key.value, session.account.toString())
    }
}

/** Spec 005, section 6. These addresses are open to everybody, so they take little: small bodies and few requests (NFR-1). */
fun Route.signIn(signIn: SignIn) {
    rateLimit(NONCE_LIMIT) {
        post(SIGN_IN_NONCE) { call.respond(SignInNonce(signIn.nonces.create())) }
    }
    rateLimit(SIGN_IN_LIMIT) {
        route(SIGN_IN) {
            install(RequestBodyLimit) { bodyLimit { MAX_SIGN_IN_BYTES } }
            post {
                call.respond(signIn.signIn(call.receive<SignInRequest>().idToken))
            }
        }
    }
}

/** Each of the two addresses counts apart from the other, and all people count together. */
internal fun Application.limitSignIn() {
    install(RateLimit) {
        for (name in listOf(SIGN_IN_LIMIT, NONCE_LIMIT)) {
            register(name) { rateLimiter(limit = MAX_REQUESTS, refillPeriod = 1.minutes) }
        }
    }
}

/** FR-14. Without a session the plugin in front of the routes has already answered. */
fun Route.signOut(accounts: AccountStore) =
    post("/sign-out") {
        accounts.signOut(call.caller.session)
        call.respond(HttpStatusCode.NoContent)
    }

private val SIGN_IN_LIMIT = RateLimitName("sign-in")
private val NONCE_LIMIT = RateLimitName("nonce")
private const val MAX_SIGN_IN_BYTES = 8 * 1024L
private const val MAX_REQUESTS = 30

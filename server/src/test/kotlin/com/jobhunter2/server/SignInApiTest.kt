package com.jobhunter2.server

import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.SignInNonce
import com.jobhunter2.api.SignInRequest
import com.jobhunter2.api.SignedIn
import com.jobhunter2.server.db.MetricsStore
import com.jobhunter2.server.db.SessionKey
import com.jobhunter2.server.db.TestDatabase
import com.nimbusds.jose.KeySourceException
import com.nimbusds.jose.jwk.source.JWKSource
import com.nimbusds.jose.proc.SecurityContext
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.RoutingNode
import io.ktor.server.routing.getAllRoutes
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

/** Test names start with the acceptance criterion from `docs/specs/005-sign-in-and-limits.md`. */
class SignInApiTest : VacancyApiCase() {
    /** The tests count people. */
    @BeforeTest
    fun clean() = runBlocking { TestDatabase.clean() }

    @Test
    fun ac1_ac2_onePersonOnTwoPhones() =
        server({ fit }) {
            val first = signIn("google-1")
            val second = signIn("google-1")
            assertEquals(first.accountId, second.accountId)
            assertNotEquals(first.session, second.session)
            for (session in listOf(first, second)) {
                assertEquals(HttpStatusCode.OK, call(HttpMethod.Get, "/applications", session = session.session).status)
            }
            assertNotEquals(first.accountId, signIn("google-2").accountId)
        }

    @Test
    fun ac3_tokenThatGoogleDidNotGiveToThisApp() =
        server({ fit }) {
            val people = people()
            val tokens =
                mapOf<String, (String) -> String>(
                    "an unknown key" to { google.token(it, key = FakeGoogle.newKey("key-2")) },
                    "a wrong key with the known name" to { google.token(it, key = FakeGoogle.newKey("key-1")) },
                    "out of date" to { google.token(it, endsIn = (-2).minutes) },
                    "another app" to { google.token(it, audience = "other.apps.googleusercontent.com") },
                    "another issuer" to { google.token(it, issuer = "https://example.com") },
                    "no person" to { google.token(it, sub = "") },
                    "no signature" to { google.token(it).substringBeforeLast('.') + "." },
                    // {"alg":"none"}
                    "no algorithm" to { "eyJhbGciOiJub25lIn0." + google.token(it).split('.')[1] + "." },
                    "not a token" to { it },
                    "nothing" to { "" },
                )
            for ((name, token) in tokens) {
                val response = post(token(nonce()))
                assertEquals(HttpStatusCode.Unauthorized, response.status, name)
                response.assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
            }
            assertEquals(people, people())
        }

    @Test
    fun ac4_ac5_nonceIsGoodForOneSignInInTenMinutes() {
        val time = TestTimeSource()
        server({ fit }, signIn = google.signIn(nonces = Nonces(time))) {
            for (nonce in listOf(null, "", "somebody-else")) {
                post(google.token(nonce)).assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
            }
            val token = google.token(nonce())
            assertEquals(HttpStatusCode.OK, post(token).status)
            post(token).assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)

            val early = nonce()
            val late = nonce()
            time += 10.minutes
            assertEquals(HttpStatusCode.OK, post(google.token(early)).status)
            time += 1.milliseconds
            post(google.token(late)).assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
        }
    }

    @Test
    fun ac6_onlyInvitedAndConfirmedAddresses() =
        server({ fit }) {
            val people = people()
            val tokens =
                listOf<(String) -> String>(
                    { google.token(it, email = "other@example.com") },
                    { google.token(it, isConfirmed = false) },
                    { google.token(it, isConfirmed = null) },
                    { google.token(it, email = null) },
                )
            for (token in tokens) {
                post(token(nonce())).assertError(HttpStatusCode.Forbidden, ErrorCode.NOT_INVITED)
            }
            assertEquals(people, people())
        }

    @Test
    fun ac7_ac9_personIsKnownByTheNumberAndNotByTheAddress() =
        server({ fit }, signIn = google.signIn(invited = listOf("Name@Example.com", "new@example.com"))) {
            val before = signIn("google-1")
            assertEquals(before.accountId, signIn("google-1", email = "NEW@example.com").accountId)
            assertNotEquals(before.accountId, signIn("google-2", email = "new@example.com").accountId)
        }

    @Test
    fun ac10_secretsAreNeitherSavedNorLogged() {
        val secrets = mutableListOf(FakeGoogle.EMAIL, FakeGoogle.NAME, "other@example.com")
        val logs =
            logsOf {
                server({ fit }) {
                    val nonce = nonce()
                    val token = google.token(nonce)
                    val session = signedIn(post(token)).session
                    secrets += listOf(nonce, token, token.substringAfterLast('.'), session)
                    post(token)
                    post(google.token(nonce(), email = "other@example.com"))
                    call(HttpMethod.Post, SIGN_IN, """{"id_token":{"$token":"$session"}}""", session = null)
                    call(HttpMethod.Post, SIGN_IN, token, session = null)
                    call(HttpMethod.Get, "/profile", session = session)
                    call(HttpMethod.Get, "/profile", session = "$session.")
                    val rows =
                        ask(
                            "select (select string_agg(a::text, '') from accounts a) || " +
                                "(select string_agg(s::text, '') from sessions s)",
                        ).orEmpty()
                    assertContains(rows, "google-1")
                    for (secret in secrets) assertFalse(secret in rows, secret)
                }
            }
        assertContains(logs, "POST /sign-in 200")
        assertContains(logs, "POST /sign-in 403")
        for (secret in secrets) {
            assertFalse(secret in logs, logs)
            assertFalse(secret in TestDatabase.logs, secret)
        }
    }

    /** The list of addresses comes from the server itself, so a new one is here too. */
    @Test
    fun ac12_ac31_withoutASessionOnlyThreeAddressesAreOpen() {
        val routes = mutableListOf<Pair<HttpMethod, String>>()
        server({ fit }) {
            application { routing { routes += (this as RoutingNode).getAllRoutes().map(::addressOf) } }
            startApplication()
            assertContains(routes, HttpMethod.Post to "/vacancies/{id}/cv-match")
            assertEquals(14, routes.size, "$routes")
            assertEquals(OPEN_ADDRESSES, routes.map { it.second }.filter { it in OPEN_ADDRESSES }.toSet())
            for ((method, path) in routes.filter { it.second !in OPEN_ADDRESSES }) {
                // The last one is the personal token that worked before the sign-in.
                for (session in listOf(null, "", "x".repeat(43), "local-only-token-for-this-computer")) {
                    val response = call(method, path.replace("{id}", UUID.randomUUID().toString()), session = session)
                    assertEquals(HttpStatusCode.Unauthorized, response.status, "$method $path $session")
                }
            }
            assertEquals(HttpStatusCode.OK, call(HttpMethod.Get, HEALTH, session = null).status)
        }
    }

    @Test
    fun ac13_sessionLivesNinetyDaysAfterTheLastRequest() =
        server({ fit }) {
            val session = signIn("google-1").session
            val used = "last_used_at > now() - interval '1 hour'"
            change(
                "update sessions set last_used_at = now() - interval '89 days', created_at = now() - interval '1 year'",
            )
            assertEquals(HttpStatusCode.OK, call(HttpMethod.Get, "/applications", session = session).status)
            assertEquals("1", ask("select count(*) from sessions where $used"))

            change("update sessions set last_used_at = now() - interval '91 days'")
            call(HttpMethod.Get, "/applications", session = session)
                .assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
            // The server deletes them at its next cleaning: this one and the one of the test case. The new one stays.
            signIn("google-1")
            assertEquals(2, accounts.deleteEndedSessions())
            assertEquals("1", ask("select count(*) from sessions"))
        }

    @Test
    fun ac14_ac15_commandsOfTheOwner() {
        lateinit var before: SignedIn
        lateinit var vacancy: String
        server({ fit }) {
            before = signIn("google-1")
            vacancy = send(VACANCY)
        }
        // The address is not in the list any more, and the server starts again.
        server({ fit }, signIn = google.signIn(invited = listOf("other@example.com"))) {
            assertEquals(HttpStatusCode.OK, call(HttpMethod.Get, "/applications", session = before.session).status)
            assertEquals(listOf("Closed sessions: 2") to null, command("close-sessions"))
            call(HttpMethod.Get, "/applications", session = before.session)
                .assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
            post(google.token(nonce())).assertError(HttpStatusCode.Forbidden, ErrorCode.NOT_INVITED)
            assertEquals("1", ask("select count(*) from vacancies where id = '$vacancy'"))

            // There are two people here, so the command wants to know whose session it is.
            val (nothing, question) = command("session")
            assertEquals(emptyList(), nothing)
            assertContains(question.orEmpty(), before.accountId)
            val session = command("session", TestDatabase.account.toString()).first.single()
            assertEquals(listOf(vacancy), applications(session))
            change("update sessions set last_used_at = now(), ends_at = ends_at - interval '59 minutes'")
            assertEquals(listOf(vacancy), applications(session))
            change("update sessions set last_used_at = now(), ends_at = ends_at - interval '1 minute'")
            call(HttpMethod.Get, "/applications", session = session)
                .assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
        }
    }

    @Test
    fun ac15_commandInANewDatabase() =
        runBlocking {
            TestDatabase.clean()
            val session = command("session").first.single()
            val account = accounts.find(SessionKey(session))?.account
            assertEquals(account, accounts.find(SessionKey(command("session").first.single()))?.account)
            // The first person gets what was done by hand.
            assertEquals(account, accounts.signIn("google-1").account)

            for (wrong in listOf(
                listOf("sessions"),
                listOf("session", "1", "2"),
                listOf("close-sessions", "now"),
                listOf("metrics", "now"),
            )) {
                assertContains(command(*wrong.toTypedArray()).second.orEmpty(), "Commands:")
            }
            assertContains(command("session", "no-such-account").second.orEmpty(), "$account")
        }

    @Test
    fun ac16_signOutClosesOnlyThisSession() =
        server({ fit }) {
            val (first, second) = signIn("google-1") to signIn("google-1")
            assertEquals(HttpStatusCode.NoContent, call(HttpMethod.Post, "/sign-out", session = first.session).status)
            for ((method, path) in listOf(HttpMethod.Get to "/applications", HttpMethod.Post to "/sign-out")) {
                call(method, path, session = first.session)
                    .assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
            }
            assertEquals(HttpStatusCode.OK, call(HttpMethod.Get, "/applications", session = second.session).status)
        }

    @Test
    fun ac33_addressesOfTheSignInTakeThirtyRequestsAMinute() =
        server({ fit }) {
            val session = signIn("google-1").session
            for (path in listOf(SIGN_IN, SIGN_IN_NONCE)) {
                val answers = List(30) { call(HttpMethod.Post, path, "{}", session = null) }
                // One request of each kind is already spent by the sign-in.
                assertEquals(29, answers.count { it.status != HttpStatusCode.TooManyRequests }, path)
                answers.last().assertError(HttpStatusCode.TooManyRequests, ErrorCode.TOO_MANY_REQUESTS)
            }
            repeat(
                40,
            ) { assertEquals(HttpStatusCode.OK, call(HttpMethod.Get, "/applications", session = session).status) }
        }

    @Test
    fun ac34_repeatedDeletionGetsTheSameAnswer() =
        server({ fit }) {
            val session = signIn("google-1").session
            val other = signIn("google-1").session
            repeat(3) {
                assertEquals(HttpStatusCode.NoContent, call(HttpMethod.Delete, "/profile", session = session).status)
            }
            call(HttpMethod.Get, "/profile", session = session)
                .assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
            call(HttpMethod.Post, "/sign-out", session = session)
                .assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
            // The second phone did not ask for the deletion.
            call(HttpMethod.Delete, "/profile", session = other)
                .assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)

            change("update sessions set ends_at = ends_at - interval '1 day' where account_id is null")
            call(HttpMethod.Delete, "/profile", session = session)
                .assertError(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHORIZED)
        }

    @Test
    fun wrongBodies() =
        server({ fit }) {
            val large = """{"id_token":"${"x".repeat(9_000)}"}"""
            for (body in listOf("", "{}", "[]", """{"id_token":null}""", """{"id_token":5}""", large)) {
                call(HttpMethod.Post, SIGN_IN, body, session = null)
                    .assertError(HttpStatusCode.BadRequest, ErrorCode.BAD_REQUEST)
            }
        }

    @Test
    fun keysOfGoogleAreNotThere() {
        val broken = JWKSource<SecurityContext> { _, _ -> throw KeySourceException("No network") }
        server({ fit }, signIn = google.signIn(keys = broken)) {
            post(google.token(nonce())).assertError(HttpStatusCode.ServiceUnavailable, ErrorCode.UNAVAILABLE)
        }
    }

    /** Many tries in a row are still no reason to say that the token is wrong. */
    @Test
    fun googleDoesNotAnswerForALongTime() {
        val silent = GoogleTokens.googleKeys("http://127.0.0.1:1/certs")
        server({ fit }, signIn = google.signIn(keys = silent)) {
            repeat(5) {
                post(google.token(nonce())).assertError(HttpStatusCode.ServiceUnavailable, ErrorCode.UNAVAILABLE)
            }
        }
    }

    private suspend fun ApplicationTestBuilder.nonce(): String {
        val response = call(HttpMethod.Post, SIGN_IN_NONCE, session = null)
        assertEquals(HttpStatusCode.OK, response.status)
        return Json.decodeFromString<SignInNonce>(response.bodyAsText()).nonce
    }

    private suspend fun ApplicationTestBuilder.post(token: String): HttpResponse =
        call(HttpMethod.Post, SIGN_IN, Json.encodeToString(SignInRequest(token)), session = null)

    private suspend fun ApplicationTestBuilder.signIn(sub: String, email: String = FakeGoogle.EMAIL): SignedIn =
        signedIn(post(google.token(nonce(), sub, email)))

    private suspend fun signedIn(response: HttpResponse): SignedIn {
        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
        return Json.decodeFromString(response.bodyAsText())
    }

    private suspend fun ApplicationTestBuilder.applications(session: String): List<String> =
        Regex("\"id\":\"([^\"]+)\"")
            .findAll(call(HttpMethod.Get, "/applications", session = session).bodyAsText())
            .map { it.groupValues[1] }
            .toList()

    /** What the command prints, and its error. */
    private suspend fun command(vararg arguments: String): Pair<List<String>, String?> {
        val lines = mutableListOf<String>()
        val error = runCommand(arguments.toList(), accounts, MetricsStore(TestDatabase.database), lines::add)
        return lines to error
    }

    private suspend fun people() = ask("select count(*) from accounts")

    private suspend fun change(sql: String) {
        TestDatabase.database.transaction { it.createStatement().use { statement -> statement.executeUpdate(sql) } }
    }

    /** A route prints itself as `/vacancies/{id}/(method:GET)`, and a limit of requests adds one more part in brackets. */
    private fun addressOf(route: RoutingNode): Pair<HttpMethod, String> {
        val (parts, path) = "$route".split('/').filter { it.isNotEmpty() }.partition { it.startsWith('(') }
        val method = parts.single { it.startsWith("(method:") }.removePrefix("(method:").removeSuffix(")")
        return HttpMethod.parse(method) to path.joinToString("/", "/")
    }
}

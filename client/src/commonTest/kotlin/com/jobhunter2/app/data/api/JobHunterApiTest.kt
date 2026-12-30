package com.jobhunter2.app.data.api

import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.Applications
import com.jobhunter2.api.Change
import com.jobhunter2.api.Profile
import com.jobhunter2.api.ProfileUpdate
import com.jobhunter2.api.SignInNonce
import com.jobhunter2.api.SignedIn
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyId
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.app.CRITERIA
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.FakeSessionStore
import com.jobhunter2.app.PROFILE
import com.jobhunter2.app.SESSION
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult
import com.jobhunter2.app.json
import com.jobhunter2.app.time
import com.jobhunter2.app.viewModelTest
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class JobHunterApiTest {
    private val key = Uuid.random()

    @Test
    fun `a text goes as it is with the session and the key`() =
        runTest {
            val server = FakeServer { json("""{"id":"v1"}""", HttpStatusCode.Accepted) }
            val text = "  Look \"here\": https://jobs.example/1?a=b&c=d\n🚲 "
            assertEquals(ApiResult.Ok(VacancyId("v1")), server.api().createVacancy(text, key, SESSION))

            val request = server.requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("https://server.example/vacancies", request.url.toString())
            assertEquals("Bearer $SESSION", request.headers[HttpHeaders.Authorization])
            assertEquals(key.toString(), request.headers["Idempotency-Key"])
            assertEquals(
                "application/json",
                request.body.contentType
                    ?.withoutParameters()
                    .toString(),
            )
            assertEquals(
                """{"text":"  Look \"here\": https://jobs.example/1?a=b&c=d\n🚲 "}""",
                request.body.toByteArray().decodeToString(),
            )
        }

    @Test
    fun `an id cannot leave its place in the address`() =
        runTest {
            val server = FakeServer { json("""{"id":"v1","status":"processing"}""") }
            server.api().vacancy("../profile?x=1")
            assertEquals(
                "https://server.example/vacancies/..%2Fprofile%3Fx=1",
                server.requests
                    .single()
                    .url
                    .toString(),
            )
        }

    @Test
    fun `another text goes to the same vacancy`() =
        runTest {
            val server = FakeServer { json("""{"id":"v1"}""", HttpStatusCode.Accepted) }
            assertEquals(ApiResult.Ok(VacancyId("v1")), server.api().replaceText("v1", "Look \"here\""))
            val request = server.requests.single()
            assertEquals("PUT /vacancies/v1/text", "${request.method.value} ${request.url.encodedPath}")
            assertEquals("Bearer $SESSION", request.headers[HttpHeaders.Authorization])
            assertEquals("""{"text":"Look \"here\""}""", request.body.toByteArray().decodeToString())
        }

    /** Spec 006, section 6. The answer has no body. */
    @Test
    fun `a comparison starts without a body`() =
        runTest {
            val server = FakeServer { respond("", HttpStatusCode.Accepted) }
            assertNull(server.api().compareWithCv("v1"))
            val request = server.requests.single()
            assertEquals("POST /vacancies/v1/cv-match", "${request.method.value} ${request.url.encodedPath}")
            assertEquals("Bearer $SESSION", request.headers[HttpHeaders.Authorization])

            server.answer =
                {
                    json(
                        """{"code":"limit_reached","opens_at":"2026-12-27T00:00:00Z"}""",
                        HttpStatusCode.TooManyRequests,
                    )
                }
            val opensAt = Instant.parse("2026-12-27T00:00:00Z")
            assertEquals(ApiFailure.LimitReached(opensAt), server.api().compareWithCv("v1"))
            // The login page of a Wi-Fi network.
            server.answer = { respond("", HttpStatusCode.OK) }
            assertEquals(ApiFailure.ServerSilent, server.api().compareWithCv("v1"))
        }

    @Test
    fun `a change says only what has changed`() =
        runTest {
            val application = """{"status":"interview","status_changed_at":"2026-12-25T10:00:00Z"}"""
            val server = FakeServer { json(application) }
            val patch =
                ApplicationPatch(
                    status = ApplicationStatus.INTERVIEW,
                    nextStepOn = Change.To(null),
                    changedAt = time("2026-12-25T10:00:00Z"),
                )
            assertEquals(
                ApiResult.Ok(Application(ApplicationStatus.INTERVIEW, time("2026-12-25T10:00:00Z"))),
                server.api().changeApplication("v1", patch),
            )
            val request = server.requests.single()
            assertEquals("PATCH /applications/v1", "${request.method.value} ${request.url.encodedPath}")
            assertEquals(
                """{"status":"interview","next_step_on":null,"changed_at":"2026-12-25T10:00:00Z"}""",
                request.body.toByteArray().decodeToString(),
            )
        }

    /** An old server does not send the number of dealbreakers. */
    @Test
    fun `the list is read with and without the new fields`() =
        runTest {
            fun row(id: String, more: String) =
                """{"id":"$id","application":{"status":"deciding","status_changed_at":"2026-12-25T10:00:00Z"},""" +
                    """"vacancy":{"status":"done","created_at":"2026-12-25T10:00:00Z"$more}}"""
            val rows = listOf(row("v1", ""), row("v2", ""","verdict":"stop","stop_count":2"""))
            val server = FakeServer { json("""{"applications":$rows}""") }
            val list = assertIs<ApiResult.Ok<Applications>>(server.api().applications()).value.applications
            assertEquals(listOf(0, 2), list.map { it.vacancy.stopCount })
            assertEquals(
                "GET /applications",
                server.requests.single().let { "${it.method.value} ${it.url.encodedPath}" },
            )
        }

    @Test
    fun `an empty answer means that the vacancy is deleted`() =
        runTest {
            val server = FakeServer { respond("", HttpStatusCode.NoContent) }
            assertNull(server.api().deleteVacancy("v1"))
            val request = server.requests.single()
            assertEquals("DELETE /vacancies/v1", "${request.method.value} ${request.url.encodedPath}")

            server.answer = { json("""{"code":"unauthorized"}""", HttpStatusCode.Unauthorized) }
            assertEquals(ApiFailure.SessionEnded, server.api().deleteVacancy("v1"))
            // A page of a hotel network is not an answer of the server.
            server.answer = { respond("<html>", HttpStatusCode.OK) }
            assertEquals(ApiFailure.ServerSilent, server.api().deleteVacancy("v1"))
            assertEquals(ApiFailure.SignedOut, server.api(FakeSessionStore(null)).deleteVacancy("v1"))
            assertEquals(3, server.requests.size)
        }

    @Test
    fun `everything is deleted with one request`() =
        runTest {
            val server = FakeServer { respond("", HttpStatusCode.NoContent) }
            assertNull(server.api().deleteEverything())
            assertEquals("DELETE /profile", server.requests.single().let { "${it.method.value} ${it.url.encodedPath}" })
            server.answer = { throw IOException("no network") }
            assertEquals(ApiFailure.ServerSilent, server.api().deleteEverything())
            assertEquals(ApiFailure.SignedOut, server.api(FakeSessionStore(null)).deleteEverything())
        }

    @Test
    fun `error codes become failures`() =
        runTest {
            val expected =
                mapOf(
                    "unauthorized" to ApiFailure.SessionEnded,
                    "not_invited" to ApiFailure.NotInvited,
                    "too_many_requests" to ApiFailure.TooManyAttempts,
                    "text_too_short" to ApiFailure.TextTooShort,
                    "text_too_long" to ApiFailure.TextTooLong,
                    "limit_reached" to ApiFailure.LimitReached(opensAt = null),
                    "not_found" to ApiFailure.NotFound,
                    "internal_error" to ApiFailure.ServerSilent,
                    "unavailable" to ApiFailure.ServerSilent,
                    "bad_request" to ApiFailure.Unknown("r1"),
                    "a_code_from_the_future" to ApiFailure.Unknown("r1"),
                )
            for ((code, failure) in expected) {
                assertFailure(failure) { json("""{"code":"$code","request_id":"r1"}""", HttpStatusCode.BadRequest) }
            }
        }

    @Test
    fun `without an answer of our server the server is silent`() =
        runTest {
            assertFailure(ApiFailure.ServerSilent) { throw IOException("no network") }
            assertFailure(ApiFailure.ServerSilent) { respond("<html>Log in to the Wi-Fi</html>") }
            assertFailure(ApiFailure.ServerSilent) { respond("Bad gateway", HttpStatusCode.BadGateway) }
            assertFailure(ApiFailure.ServerSilent) { json("""{"code":"new"}""", HttpStatusCode.InternalServerError) }
        }

    /** With the virtual clock of the test: a real wait would take 20 seconds. */
    @Test
    fun `no answer in 20 seconds means that the server is silent`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { awaitCancellation() }
            assertEquals(ApiResult.Failed(ApiFailure.ServerSilent), server.api().vacancy("v1"))
            assertEquals(20_000, currentTime)
        }

    @Test
    fun `a redirect does not get the session`() =
        runTest {
            val server =
                FakeServer {
                    respond(
                        "",
                        HttpStatusCode.Found,
                        headersOf(HttpHeaders.Location, "https://stranger.example/"),
                    )
                }
            assertEquals(ApiResult.Failed(ApiFailure.ServerSilent), server.api().vacancy("v1"))
            assertEquals(1, server.requests.size)
        }

    @Test
    fun `an answer of a newer server is read or needs an update`() =
        runTest {
            val known =
                FakeServer { json("""{"id":"v1","status":"page_unavailable","reason":"new_one","extra":[1]}""") }
            val vacancy = assertIs<ApiResult.Ok<Vacancy>>(known.api().vacancy("v1")).value
            assertEquals(VacancyStatus.PAGE_UNAVAILABLE to null, vacancy.status to vacancy.reason)

            assertFailure(ApiFailure.AppOutdated) { json("""{"id":"v1","status":"archived"}""") }
            assertFailure(ApiFailure.AppOutdated) { json("""{"id":"v1","status":"done","analyzed_at":"yesterday"}""") }
        }

    @Test
    fun `nothing is sent without a session`() =
        runTest {
            val server = FakeServer { error("No request is expected") }
            assertEquals(ApiResult.Failed(ApiFailure.SignedOut), server.api(FakeSessionStore(null)).vacancy("v1"))
        }

    /** Spec 005, section 6. Nobody has a session yet, so the old one must not be there. */
    @Test
    fun `a sign-in has two requests without a session`() =
        runTest {
            val server = FakeServer { json("""{"nonce":"n1"}""") }
            assertEquals("n1", assertIs<ApiResult.Ok<SignInNonce>>(server.api().signInNonce()).value.nonce)
            server.answer = { json("""{"session":"s1","account_id":"a1"}""") }
            val signedIn = assertIs<ApiResult.Ok<SignedIn>>(server.api().signIn("google")).value
            assertEquals("s1" to "a1", signedIn.session to signedIn.accountId)
            assertEquals(
                listOf("POST /sign-in/nonce", "POST /sign-in"),
                server.requests.map { "${it.method.value} ${it.url.encodedPath}" },
            )
            assertTrue(server.requests.none { HttpHeaders.Authorization in it.headers })
            assertEquals(
                """{"id_token":"google"}""",
                server.requests
                    .last()
                    .body
                    .toByteArray()
                    .decodeToString(),
            )
        }

    @Test
    fun `a sign-out closes the session that it gets`() =
        runTest {
            val server = FakeServer { respond("", HttpStatusCode.NoContent) }
            assertNull(server.api(FakeSessionStore(null)).signOut("s1"))
            val request = server.requests.single()
            assertEquals("POST /sign-out", "${request.method.value} ${request.url.encodedPath}")
            assertEquals("Bearer s1", request.headers[HttpHeaders.Authorization])
        }

    @Test
    fun `an update of the profile has only what changes`() =
        runTest {
            val server = FakeServer { json(PROFILE) }
            val updates =
                listOf(
                    ProfileUpdate(criteria = CRITERIA) to
                        """{"criteria":{"work_modes":["remote"],"contracts":["b2b"],"polish":"up_to_b1","english":"b2"}}""",
                    ProfileUpdate(cv = Change.To("Android developer")) to """{"cv":"Android developer"}""",
                    ProfileUpdate(cv = Change.To(null)) to """{"cv":null}""",
                )
            for ((update, body) in updates) {
                assertEquals(CRITERIA, assertIs<ApiResult.Ok<Profile>>(server.api().saveProfile(update)).value.criteria)
                val request = server.requests.last()
                assertEquals("PUT https://server.example/profile", "${request.method.value} ${request.url}")
                assertEquals(body, request.body.toByteArray().decodeToString())
            }
        }

    private suspend fun assertFailure(
        expected: ApiFailure,
        answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ) = assertEquals(ApiResult.Failed(expected), FakeServer(answer = answer).api().vacancy("v1"))
}

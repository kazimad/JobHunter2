package com.jobhunter2.server

import com.jobhunter2.analysis.MinRate
import com.jobhunter2.api.ApiError
import com.jobhunter2.api.ErrorCode
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import java.sql.SQLException
import java.sql.SQLTransientConnectionException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Test names start with the acceptance criterion from `docs/specs/001-vacancy-analysis.md`. */
class ApiTest {
    @Test
    fun healthAnswersOk() =
        api {
            val response = client.get("/health")
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("""{"status":"ok"}""", response.bodyAsText())
        }

    @Test
    fun ac31_healthWithoutTheDatabase() =
        api(isReady = false) {
            client.get("/health").assertError(HttpStatusCode.ServiceUnavailable, ErrorCode.UNAVAILABLE)
        }

    @Test
    fun lostDatabaseIsNotOurBug() =
        api {
            client.get("/lost-database").assertError(HttpStatusCode.ServiceUnavailable, ErrorCode.UNAVAILABLE)
            client.get("/stopping-database").assertError(HttpStatusCode.ServiceUnavailable, ErrorCode.UNAVAILABLE)
            client.get("/wrong-sql").assertError(HttpStatusCode.InternalServerError, ErrorCode.INTERNAL_ERROR)
        }

    @Test
    fun ac28_unknownPath() = api { client.get("/nothing").assertError(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND) }

    @Test
    fun wrongMethod() =
        api { client.post("/health").assertError(HttpStatusCode.MethodNotAllowed, ErrorCode.METHOD_NOT_ALLOWED) }

    @Test
    fun ac29_exceptionTextStaysInside() {
        val logs =
            logsOf {
                api { client.get("/fail").assertError(HttpStatusCode.InternalServerError, ErrorCode.INTERNAL_ERROR) }
            }
        assertFalse(SECRET in logs, logs)
        assertContains(logs, "java.lang.IllegalStateException\n    at com.jobhunter2.server.ApiTest")
        assertContains(logs, "Caused by: java.lang.IllegalArgumentException")
    }

    @Test
    fun ac29_unreadableBodyStaysOutOfLogs() {
        val bodies = listOf("""{"amount": "$SECRET"}""", SECRET, "", """{"amount": 1, "currency": "$SECRET"}""")
        val logs =
            logsOf {
                api {
                    for (body in bodies) {
                        client
                            .post("/rate") {
                                contentType(ContentType.Application.Json)
                                setBody(body)
                            }.assertError(HttpStatusCode.BadRequest, ErrorCode.BAD_REQUEST)
                    }
                }
            }
        assertFalse(SECRET in logs, logs)
    }

    @Test
    fun wrongContentType() =
        api {
            client
                .post("/rate") {
                    contentType(ContentType.Text.Plain)
                    setBody("1")
                }.assertError(HttpStatusCode.UnsupportedMediaType, ErrorCode.UNSUPPORTED_MEDIA_TYPE)
        }

    @Test
    fun requestNumberIsOursAndIsInTheLogs() {
        var number = ""
        val logs =
            logsOf {
                api {
                    val response = client.get("/health?mail=$SECRET") { header(HttpHeaders.XRequestId, SECRET) }
                    number = response.headers[HttpHeaders.XRequestId].orEmpty()
                    assertNotEquals(number, client.get("/health").headers[HttpHeaders.XRequestId])
                }
            }
        assertTrue(number.isNotEmpty())
        assertContains(logs, "[$number]")
        assertContains(logs, "GET /health 200")
        assertFalse(SECRET in logs, logs)
    }

    private fun api(isReady: Boolean = true, test: suspend ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application {
                api { isReady }
                routing {
                    get("/fail") { throw IllegalStateException(SECRET, IllegalArgumentException(SECRET)) }
                    get("/lost-database") { throw SQLTransientConnectionException(SECRET) }
                    get("/stopping-database") { throw SQLException(SECRET, "57P01") }
                    get("/wrong-sql") { throw SQLException(SECRET, "42601") }
                    post("/rate") { call.respond(call.receive<MinRate>()) }
                }
            }
            test()
        }

    private suspend fun HttpResponse.assertError(expected: HttpStatusCode, code: ErrorCode) {
        assertEquals(expected, status)
        val text = bodyAsText()
        assertFalse(SECRET in text, text)
        assertEquals(ApiError(code, headers[HttpHeaders.XRequestId].orEmpty()), Json.decodeFromString(text))
    }

    private companion object {
        const val SECRET = "a-piece-of-a-vacancy"
    }
}

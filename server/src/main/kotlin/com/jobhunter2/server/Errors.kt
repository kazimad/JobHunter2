package com.jobhunter2.server

import com.jobhunter2.api.ApiError
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.server.db.LimitReachedException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.NotFoundException
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.server.plugins.UnsupportedMediaTypeException
import io.ktor.server.plugins.callid.callId
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.ContentTransformationException
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import kotlinx.coroutines.CancellationException
import java.sql.SQLException
import java.sql.SQLTransientConnectionException
import kotlin.time.Instant

private val ErrorCode.status: HttpStatusCode
    get() =
        when (this) {
            ErrorCode.BAD_REQUEST -> HttpStatusCode.BadRequest
            ErrorCode.UNAUTHORIZED -> HttpStatusCode.Unauthorized
            ErrorCode.NOT_INVITED -> HttpStatusCode.Forbidden
            ErrorCode.NOT_FOUND -> HttpStatusCode.NotFound
            ErrorCode.METHOD_NOT_ALLOWED -> HttpStatusCode.MethodNotAllowed
            ErrorCode.UNSUPPORTED_MEDIA_TYPE -> HttpStatusCode.UnsupportedMediaType
            ErrorCode.TEXT_TOO_SHORT, ErrorCode.TEXT_TOO_LONG, ErrorCode.NO_CV, ErrorCode.NOT_ANALYZED ->
                HttpStatusCode.BadRequest
            ErrorCode.LIMIT_REACHED, ErrorCode.TOO_MANY_REQUESTS -> HttpStatusCode.TooManyRequests
            ErrorCode.INTERNAL_ERROR -> HttpStatusCode.InternalServerError
            ErrorCode.UNAVAILABLE -> HttpStatusCode.ServiceUnavailable
        }

suspend fun ApplicationCall.respondError(code: ErrorCode, opensAt: Instant? = null) {
    // HTTP requires the name of the scheme in every 401.
    if (code == ErrorCode.UNAUTHORIZED) response.header(HttpHeaders.WWWAuthenticate, "Bearer")
    respond(code.status, ApiError(code, callId.orEmpty(), opensAt))
}

/** An expected problem of a request. */
class ApiException(
    val code: ErrorCode,
) : Exception()

/** Gives every error the same body (FR-17). */
fun Application.installErrors() {
    install(StatusPages) {
        exception<Throwable> { call, error ->
            when (error) {
                is CancellationException -> throw error
                is ApiException -> call.respondError(error.code)
                is LimitReachedException -> call.respondError(ErrorCode.LIMIT_REACHED, error.opensAt)
                is GoogleUnavailableException -> call.respondError(ErrorCode.UNAVAILABLE)
                is PayloadTooLargeException if call.request.path() == SIGN_IN ->
                    call.respondError(
                        ErrorCode.BAD_REQUEST,
                    )
                // Only a text can be that large: a vacancy or a CV.
                is PayloadTooLargeException -> call.respondError(ErrorCode.TEXT_TOO_LONG)
                is BadRequestException -> call.respondError(ErrorCode.BAD_REQUEST)
                is NotFoundException -> call.respondError(ErrorCode.NOT_FOUND)
                is UnsupportedMediaTypeException, is ContentTransformationException ->
                    call.respondError(ErrorCode.UNSUPPORTED_MEDIA_TYPE)

                is SQLException if error.sqlState == LOST_REFERENCE -> call.respondError(ErrorCode.UNAUTHORIZED)

                else -> {
                    call.application.log.error(error.withoutMessages())
                    call.respondError(if (error.isLostDatabase()) ErrorCode.UNAVAILABLE else ErrorCode.INTERNAL_ERROR)
                }
            }
        }
        // Answers that Ktor makes itself, without an exception and without a body.
        val codes =
            listOf(
                ErrorCode.NOT_FOUND,
                ErrorCode.METHOD_NOT_ALLOWED,
                ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                ErrorCode.TOO_MANY_REQUESTS,
            )
        for (code in codes) {
            status(code.status) { call, _ -> call.respondError(code) }
        }
    }
}

/** The database does not answer or is stopping: class 08 is a connection problem, 57P is a shutdown. */
private fun Throwable.isLostDatabase(): Boolean =
    this is SQLTransientConnectionException ||
        this is SQLException &&
        sqlState.orEmpty().let { it.startsWith("08") || it.startsWith("57P") }

/**
 * The person deleted their data from another phone while this request ran (spec 005, FR-23). A request writes only one
 * reference that can be lost like this: the one to the account.
 */
private const val LOST_REFERENCE = "23503"

/**
 * Types and places in the code, without messages: a message may hold a piece of a vacancy (FR-16).
 * For example, a JSON error quotes the text that it could not read.
 */
internal fun Throwable.withoutMessages(): String =
    generateSequence(this) { it.cause }
        .take(MAX_CAUSES)
        .joinToString("\nCaused by: ") { error ->
            val places = error.stackTrace.take(MAX_PLACES).joinToString("") { "\n    at $it" }
            error.javaClass.name + places
        }

private const val MAX_CAUSES = 5
private const val MAX_PLACES = 15

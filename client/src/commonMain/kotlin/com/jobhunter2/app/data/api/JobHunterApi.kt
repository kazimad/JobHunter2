package com.jobhunter2.app.data.api

import com.jobhunter2.api.ApiError
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.Applications
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.Profile
import com.jobhunter2.api.ProfileUpdate
import com.jobhunter2.api.SignInNonce
import com.jobhunter2.api.SignInRequest
import com.jobhunter2.api.SignedIn
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyId
import com.jobhunter2.api.VacancyText
import com.jobhunter2.app.domain.account.SessionStore
import com.jobhunter2.app.domain.account.SignInServer
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.appendPathSegments
import io.ktor.http.content.TextContent
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.http.takeFrom
import kotlinx.coroutines.flow.first
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.uuid.Uuid

/**
 * The API of the server (section 6 of every spec). It never throws because of the network or the server.
 * There is no log here on purpose: requests carry the session and texts of vacancies.
 */
class JobHunterApi(
    private val serverUrl: String,
    private val sessions: SessionStore,
    engine: HttpClientEngine,
) : SignInServer {
    private val http =
        HttpClient(engine) {
            // Our server never redirects. A Wi-Fi login page does, and it must not get the session.
            followRedirects = false
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                requestTimeoutMillis = 20_000
            }
        }
    private val json =
        Json {
            ignoreUnknownKeys = true
            // An unknown value becomes the default one, for example an unknown error code becomes null.
            coerceInputValues = true
        }

    /** The first step of a sign-in: a number that Google puts into its token (005, FR-3). */
    override suspend fun signInNonce(): ApiResult<SignInNonce> =
        send(null, HttpMethod.Post, "sign-in", "nonce") { }.read()

    /** The server checks the token of Google and opens a session. Nothing is saved here. */
    override suspend fun signIn(idToken: String): ApiResult<SignedIn> =
        send(null, HttpMethod.Post, "sign-in") { setJson(json.encodeToString(SignInRequest(idToken))) }.read()

    /** Closes [session]. It can be another one than the phone has now, or the phone has none any more. */
    override suspend fun signOut(session: String): ApiFailure? = send(session, HttpMethod.Post, "sign-out") { }.failure

    /** The session of the next request, null when there is none. */
    suspend fun session(): String? = sessions.session.first()

    /** Null when nothing is saved yet (spec 004). */
    suspend fun profile(): ApiResult<Profile?> {
        val session = session() ?: return ApiResult.Failed(ApiFailure.SignedOut)
        val answer = send(session, HttpMethod.Get, "profile") { }
        return if (answer.failure == ApiFailure.NotFound) ApiResult.Ok(null) else answer.read()
    }

    /** The answer comes when all verdicts are computed again. The same update can be sent twice. */
    suspend fun saveProfile(update: ProfileUpdate): ApiResult<Profile> =
        call(HttpMethod.Put, "profile") { setJson(json.encodeToString(update)) }

    /** Deletes everything that the server has about the user (spec 004, FR-22). Null means that it is done. It can be sent twice. */
    suspend fun deleteEverything(): ApiFailure? {
        val session = session() ?: return ApiFailure.SignedOut
        return send(session, HttpMethod.Delete, "profile") { }.failure
    }

    /**
     * Sends [text] as it is, the server decides what it is. The same [key] never starts a second analysis (002, FR-3).
     * The vacancy goes to the account of [session].
     */
    suspend fun createVacancy(text: String, key: Uuid, session: String?): ApiResult<VacancyId> =
        sendAs(session, HttpMethod.Post, "vacancies") {
            header("Idempotency-Key", key.toString())
            setJson(json.encodeToString(VacancyText(text)))
        }

    suspend fun vacancy(id: String): ApiResult<Vacancy> = call(HttpMethod.Get, "vacancies", id)

    /** Starts a new analysis of the same vacancy (002, FR-15). The same text during its analysis changes nothing. */
    suspend fun replaceText(id: String, text: String): ApiResult<VacancyId> =
        call(HttpMethod.Put, "vacancies", id, "text") { setJson(json.encodeToString(VacancyText(text))) }

    /**
     * Starts a comparison with the CV (006, section 6). Null means that it runs or is ready. The same request can be sent twice.
     * An unknown failure can mean that the CV is gone: the vacancy tells it.
     */
    suspend fun compareWithCv(id: String): ApiFailure? {
        val session = session() ?: return ApiFailure.SignedOut
        return send(session, HttpMethod.Post, "vacancies", id, "cv-match") { }.failure
    }

    suspend fun applications(): ApiResult<Applications> = call(HttpMethod.Get, "applications")

    /** The same [patch] can be sent twice (spec 003, AC-36). */
    suspend fun changeApplication(id: String, patch: ApplicationPatch): ApiResult<Application> =
        call(HttpMethod.Patch, "applications", id) { setJson(json.encodeToString(patch)) }

    /** Null means that the server does not have the vacancy any more. */
    suspend fun deleteVacancy(id: String): ApiFailure? {
        val session = session() ?: return ApiFailure.SignedOut
        return send(session, HttpMethod.Delete, "vacancies", id) { }.failure
    }

    private fun HttpRequestBuilder.setJson(body: String) = setBody(TextContent(body, ContentType.Application.Json))

    private suspend inline fun <reified T> call(
        method: HttpMethod,
        vararg path: String,
        noinline request: HttpRequestBuilder.() -> Unit = {},
    ): ApiResult<T> = sendAs(session(), method, *path, request = request)

    private suspend inline fun <reified T> sendAs(
        session: String?,
        method: HttpMethod,
        vararg path: String,
        noinline request: HttpRequestBuilder.() -> Unit,
    ): ApiResult<T> {
        if (session == null) return ApiResult.Failed(ApiFailure.SignedOut)
        return send(session, method, *path, request = request).read()
    }

    private inline fun <reified T> Answer.read(): ApiResult<T> {
        if (failure != null) return ApiResult.Failed(failure)
        return try {
            ApiResult.Ok(json.decodeFromString<T>(body))
        } catch (_: IllegalArgumentException) {
            // Not only SerializationException: a date in a new format throws its own exception.
            ApiResult.Failed(ApiFailure.AppOutdated)
        }
    }

    private class Answer(
        val body: String = "",
        val failure: ApiFailure? = null,
    )

    /** Only the two addresses of the sign-in need no [session]. */
    private suspend fun send(
        session: String?,
        method: HttpMethod,
        vararg path: String,
        request: HttpRequestBuilder.() -> Unit,
    ): Answer =
        try {
            val response =
                http.request {
                    this.method = method
                    url.takeFrom(serverUrl).appendPathSegments(path.toList(), encodeSlash = true)
                    if (session != null) bearerAuth(session)
                    request()
                }
            val body = response.bodyAsText()
            val isJson = response.contentType()?.match(ContentType.Application.Json) == true
            when {
                response.status == HttpStatusCode.NoContent -> Answer()
                response.status == HttpStatusCode.Accepted && body.isEmpty() -> Answer()
                // Something else answered: a proxy, or the login page of a Wi-Fi network.
                !isJson -> Answer(failure = ApiFailure.ServerSilent)
                response.status.isSuccess() -> Answer(body)
                else -> Answer(failure = failure(response.status, body, response.headers[HttpHeaders.XRequestId]))
            }
        } catch (_: IOException) {
            Answer(failure = ApiFailure.ServerSilent)
        }

    private fun failure(status: HttpStatusCode, body: String, requestId: String?): ApiFailure {
        val error =
            try {
                json.decodeFromString<ApiError>(body)
            } catch (_: SerializationException) {
                ApiError()
            }
        return when (error.code) {
            ErrorCode.UNAUTHORIZED -> ApiFailure.SessionEnded
            ErrorCode.NOT_INVITED -> ApiFailure.NotInvited
            ErrorCode.TOO_MANY_REQUESTS -> ApiFailure.TooManyAttempts
            ErrorCode.TEXT_TOO_SHORT -> ApiFailure.TextTooShort
            ErrorCode.TEXT_TOO_LONG -> ApiFailure.TextTooLong
            ErrorCode.LIMIT_REACHED -> ApiFailure.LimitReached(error.opensAt)
            ErrorCode.NOT_FOUND -> ApiFailure.NotFound
            ErrorCode.INTERNAL_ERROR, ErrorCode.UNAVAILABLE -> ApiFailure.ServerSilent
            // The app offers a comparison only when it can be, so what it knows is old. The vacancy has the new state.
            ErrorCode.NO_CV, ErrorCode.NOT_ANALYZED,
            ErrorCode.BAD_REQUEST, ErrorCode.METHOD_NOT_ALLOWED, ErrorCode.UNSUPPORTED_MEDIA_TYPE, null,
            ->
                if (status.value >= 500) {
                    ApiFailure.ServerSilent
                } else {
                    ApiFailure.Unknown(error.requestId.ifEmpty { requestId.orEmpty() })
                }
        }
    }
}

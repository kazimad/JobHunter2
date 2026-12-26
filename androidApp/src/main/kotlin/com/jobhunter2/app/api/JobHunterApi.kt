package com.jobhunter2.app.api

import com.jobhunter2.api.ApiError
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.Applications
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.Profile
import com.jobhunter2.api.ProfileUpdate
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyId
import com.jobhunter2.api.VacancyText
import com.jobhunter2.app.connection.TokenStore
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
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.util.UUID

/**
 * The API of the server (section 6 of every spec). It never throws because of the network or the server.
 * There is no log here on purpose: requests carry the token and texts of vacancies.
 */
class JobHunterApi(
    private val serverUrl: String,
    private val tokens: TokenStore,
    engine: HttpClientEngine,
) {
    private val http =
        HttpClient(engine) {
            // Our server never redirects. A Wi-Fi login page does, and it must not get the token.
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

    /** Tries a [token] that is not saved yet. The answer is the same as of [profile]. */
    suspend fun check(token: String): ApiResult<Profile?> {
        // Such a character cannot be in a header, so the server never gave this token.
        if (token.isEmpty() || token.any { it !in '!'..'~' }) return ApiResult.Failed(ApiFailure.WrongToken)
        return send(token, HttpMethod.Get, "profile") { }.toProfile()
    }

    /** Null when nothing is saved yet (spec 004). */
    suspend fun profile(): ApiResult<Profile?> {
        val token = tokens.token.first() ?: return ApiResult.Failed(ApiFailure.NotConnected)
        return send(token, HttpMethod.Get, "profile") { }.toProfile()
    }

    /** The answer comes when all verdicts are computed again. The same update can be sent twice. */
    suspend fun saveProfile(update: ProfileUpdate): ApiResult<Profile> =
        call(HttpMethod.Put, "profile") { setJson(json.encodeToString(update)) }

    /** Deletes everything that the server has about the user (spec 004, FR-22). Null means that it is done. It can be sent twice. */
    suspend fun deleteEverything(): ApiFailure? {
        val token = tokens.token.first() ?: return ApiFailure.NotConnected
        return send(token, HttpMethod.Delete, "profile") { }.failure
    }

    private fun Answer.toProfile(): ApiResult<Profile?> =
        if (failure ==
            ApiFailure.NotFound
        ) {
            ApiResult.Ok(null)
        } else {
            read()
        }

    /** Sends [text] as it is, the server decides what it is. The same [key] never starts a second analysis (002, FR-3). */
    suspend fun createVacancy(text: String, key: UUID): ApiResult<VacancyId> =
        call(HttpMethod.Post, "vacancies") {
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
        val token = tokens.token.first() ?: return ApiFailure.NotConnected
        return send(token, HttpMethod.Post, "vacancies", id, "cv-match") { }.failure
    }

    suspend fun applications(): ApiResult<Applications> = call(HttpMethod.Get, "applications")

    /** The same [patch] can be sent twice (spec 003, AC-36). */
    suspend fun changeApplication(id: String, patch: ApplicationPatch): ApiResult<Application> =
        call(HttpMethod.Patch, "applications", id) { setJson(json.encodeToString(patch)) }

    /** Null means that the server does not have the vacancy any more. */
    suspend fun deleteVacancy(id: String): ApiFailure? {
        val token = tokens.token.first() ?: return ApiFailure.NotConnected
        return send(token, HttpMethod.Delete, "vacancies", id) { }.failure
    }

    private fun HttpRequestBuilder.setJson(body: String) = setBody(TextContent(body, ContentType.Application.Json))

    private suspend inline fun <reified T> call(
        method: HttpMethod,
        vararg path: String,
        noinline request: HttpRequestBuilder.() -> Unit = {},
    ): ApiResult<T> {
        val token = tokens.token.first() ?: return ApiResult.Failed(ApiFailure.NotConnected)
        return send(token, method, *path, request = request).read()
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

    private suspend fun send(
        token: String,
        method: HttpMethod,
        vararg path: String,
        request: HttpRequestBuilder.() -> Unit,
    ): Answer =
        try {
            val response =
                http.request {
                    this.method = method
                    url.takeFrom(serverUrl).appendPathSegments(path.toList(), encodeSlash = true)
                    bearerAuth(token)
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
            ErrorCode.UNAUTHORIZED -> ApiFailure.WrongToken
            ErrorCode.TEXT_TOO_SHORT -> ApiFailure.TextTooShort
            ErrorCode.TEXT_TOO_LONG -> ApiFailure.TextTooLong
            ErrorCode.LIMIT_REACHED -> ApiFailure.LimitReached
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

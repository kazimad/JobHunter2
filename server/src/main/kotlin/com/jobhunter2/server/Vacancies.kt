package com.jobhunter2.server

import com.jobhunter2.analysis.TextError
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.Vacancy
import com.jobhunter2.api.VacancyId
import com.jobhunter2.api.VacancyText
import com.jobhunter2.extraction.checkVacancyText
import com.jobhunter2.extraction.firstLink
import com.jobhunter2.server.db.StoredVacancy
import com.jobhunter2.server.db.VacancyStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import java.util.UUID

/** Enough for 20,000 characters in any JSON encoding. */
internal const val MAX_BODY_BYTES = 256 * 1024L
const val IDEMPOTENCY_KEY = "Idempotency-Key"

/** Specs 001 and 002, section 6. `DELETE` is in [applications]. */
fun Route.vacancies(store: VacancyStore, runner: AnalysisRunner) =
    route("/vacancies") {
        install(RequestBodyLimit) { bodyLimit { MAX_BODY_BYTES } }

        post {
            val key =
                call.request.header(IDEMPOTENCY_KEY)?.let {
                    it.toUuid()
                        ?: throw ApiException(ErrorCode.BAD_REQUEST)
                }
            val text = call.receive<VacancyText>().text.storable()
            val link = firstLink(text)
            val error = checkVacancyText(text)
            // Too little for an analysis, so the vacancy is behind the link (spec 002, FR-2).
            if (error == TextError.TOO_SHORT && link != null) {
                val (task, isReady) = store.createFromLink(call.account, link, key)
                runner.start(task)
                val status = if (isReady) HttpStatusCode.OK else HttpStatusCode.Accepted
                call.respond(status, VacancyId(task.id.toString()))
                return@post
            }
            error?.let { throw it.toException() }
            val task = store.create(call.account, text, link, key)
            runner.start(task)
            call.respond(HttpStatusCode.Accepted, VacancyId(task.id.toString()))
        }

        get("/{id}") {
            val vacancy = store.find(call.account, call.vacancyId()) ?: throw ApiException(ErrorCode.NOT_FOUND)
            call.respond(vacancy.toApi())
        }

        put("/{id}/text") {
            val id = call.vacancyId()
            val text = call.receive<VacancyText>().text.storable()
            checkVacancyText(text)?.let { throw it.toException() }
            val task =
                store.replaceText(call.account, id, text, firstLink(text)) ?: throw ApiException(ErrorCode.NOT_FOUND)
            runner.start(task)
            call.respond(HttpStatusCode.Accepted, VacancyId(task.id.toString()))
        }
    }

private fun TextError.toException(): ApiException =
    when (this) {
        TextError.TOO_SHORT -> ApiException(ErrorCode.TEXT_TOO_SHORT)
        TextError.TOO_LONG -> ApiException(ErrorCode.TEXT_TOO_LONG)
    }

/** PostgreSQL cannot keep the zero character and half of a surrogate pair. Both can come in JSON as `\u0000` and `\ud83d`. */
internal fun String.storable(): String = replace('\u0000', ' ').encodeToByteArray().decodeToString()

internal fun ApplicationCall.vacancyId(): UUID = parameters["id"]?.toUuid() ?: throw ApiException(ErrorCode.NOT_FOUND)

private fun String.toUuid(): UUID? =
    try {
        UUID.fromString(this)
    } catch (_: IllegalArgumentException) {
        null
    }

private fun StoredVacancy.toApi() =
    Vacancy(
        id = id.toString(),
        status = status,
        reason = reason,
        title = title,
        company = company,
        verdict = analysis?.verdict,
        facts = facts,
        stopFactors = analysis?.stopFactors,
        questions = analysis?.questions,
        text = text,
        sourceUrl = sourceUrl,
        analyzedAt = analyzedAt,
        application = application,
        cvMatch = match,
    )

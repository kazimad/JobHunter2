package com.jobhunter2.server

import com.jobhunter2.analysis.MAX_NOTE_LENGTH
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationPatch
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.Applications
import com.jobhunter2.api.Change
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.applyTo
import com.jobhunter2.server.db.ApplicationStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.route
import kotlin.time.Instant

/** Spec 003, section 6. */
fun Route.applications(store: ApplicationStore) {
    delete("/vacancies/{id}") {
        store.delete(call.account, call.vacancyId())
        call.respond(HttpStatusCode.NoContent)
    }

    route("/applications") {
        install(RequestBodyLimit) { bodyLimit { MAX_BODY_BYTES } }

        get { call.respond(Applications(store.all(call.account))) }

        patch("/{id}") {
            val id = call.vacancyId()
            val patch = call.receive<ApplicationPatch>().checked()
            call.respond(store.change(call.account, id, patch) ?: throw ApiException(ErrorCode.NOT_FOUND))
        }
    }
}

private fun ApplicationPatch.checked(): ApplicationPatch {
    val date = (nextStepOn as? Change.To)?.value
    // PostgreSQL has a smaller calendar than Kotlin.
    if (date != null && date.year !in 1..9999) throw ApiException(ErrorCode.BAD_REQUEST)
    val text = (note as? Change.To)?.value?.storable() ?: return this
    if (text.length > MAX_NOTE_LENGTH) throw ApiException(ErrorCode.BAD_REQUEST)
    return copy(note = Change.To(text))
}

/**
 * The clock of the phone may be wrong, so the time of the action is kept between [createdAt] and [now] (FR-29).
 * The same status again is not a change and does not touch its time.
 */
internal fun Application.changedBy(patch: ApplicationPatch, createdAt: Instant, now: Instant): Application {
    val newStatus = patch.status ?: status
    val isMoved = newStatus != status
    val oldStep =
        // The date was about the previous stage (FR-14).
        if (isMoved && newStatus in setOf(ApplicationStatus.INTERVIEW, ApplicationStatus.OFFER)) null else nextStepOn
    return Application(
        status = newStatus,
        statusChangedAt = if (isMoved) maxOf(createdAt, minOf(patch.changedAt ?: now, now)) else statusChangedAt,
        nextStepOn = if (newStatus.isFinal) null else patch.nextStepOn.applyTo(oldStep),
        note = patch.note.applyTo(note),
    )
}

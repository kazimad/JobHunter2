package com.jobhunter2.server

import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.HOURS_PER_WEEK
import com.jobhunter2.analysis.MAX_CV_LENGTH
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.Change
import com.jobhunter2.api.ContactKind
import com.jobhunter2.api.ErrorCode
import com.jobhunter2.api.Profile
import com.jobhunter2.api.ProfileUpdate
import com.jobhunter2.extraction.removeContacts
import com.jobhunter2.server.db.AccountStore
import com.jobhunter2.server.db.ProfileStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/** Spec 004, section 6. */
fun Route.profile(store: ProfileStore, accounts: AccountStore) =
    route(PROFILE) {
        install(RequestBodyLimit) { bodyLimit { MAX_BODY_BYTES } }

        get {
            val profile = store.find(call.account) ?: throw ApiException(ErrorCode.NOT_FOUND)
            call.respond(Profile(profile.criteria, profile.cv, profile.updatedAt))
        }

        put {
            val update = readUpdate(call.receive<JsonObject>())
            val (cv, removed) = cleanCv(update.cv)
            val (profile, changedVerdicts) = store.save(call.account, update.criteria, cv)
            call.respond(Profile(profile.criteria, profile.cv, profile.updatedAt, changedVerdicts, removed))
        }

        delete {
            accounts.delete(call.account, call.caller.session)
            call.respond(HttpStatusCode.NoContent)
        }
    }

/** An unknown field is an error: the user would think that a new criterion is saved and works. */
private fun readUpdate(body: JsonObject): ProfileUpdate {
    val update =
        try {
            Json.decodeFromJsonElement<ProfileUpdate>(body)
        } catch (_: IllegalArgumentException) {
            throw ApiException(ErrorCode.BAD_REQUEST)
        }
    val isEmpty = update.criteria == null && update.cv == Change.Keep
    if (isEmpty || update.criteria?.isValid() == false) throw ApiException(ErrorCode.BAD_REQUEST)
    return update
}

/** FR-1 and FR-5. Languages and names of values are checked by their types. */
internal fun Criteria.isValid(): Boolean =
    workModes.isNotEmpty() &&
        WorkMode.NOT_STATED !in workModes &&
        contracts.isNotEmpty() &&
        ContractType.NOT_STATED !in contracts &&
        maxHoursPerWeek.let { it == null || it in HOURS_PER_WEEK } &&
        minRate.let { it == null || it.amount > 0 }

/** The text with contacts stays inside this function (FR-13). An empty text removes the CV. */
private fun cleanCv(cv: Change<String>): Pair<Change<String>, List<ContactKind>> {
    val text = (cv as? Change.To)?.value?.storable() ?: return cv to emptyList()
    if (text.length > MAX_CV_LENGTH) throw ApiException(ErrorCode.TEXT_TOO_LONG)
    val (clean, removed) = removeContacts(text)
    return Change.To(clean.trim().ifEmpty { null }) to removed
}

package com.jobhunter2.server

import com.jobhunter2.api.ErrorCode
import com.jobhunter2.server.db.AccountStore
import com.jobhunter2.server.db.ApplicationStore
import com.jobhunter2.server.db.FoundSession
import com.jobhunter2.server.db.MatchStore
import com.jobhunter2.server.db.ProfileStore
import com.jobhunter2.server.db.SessionKey
import com.jobhunter2.server.db.VacancyStore
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.callid.CallId
import io.ktor.server.plugins.callid.callIdMdc
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/** Everything that the addresses of the API need. */
class Services(
    val signIn: SignIn,
    val accounts: AccountStore,
    val vacancies: VacancyStore,
    val runner: AnalysisRunner,
    val matches: MatchStore,
    val matchRunner: MatchRunner,
    val applications: ApplicationStore,
    val profiles: ProfileStore,
)

/** The whole server. [isReady] tells whether the database answers. */
fun Application.jobHunter(services: Services, isReady: suspend () -> Boolean) {
    api(services.accounts::find, isReady)
    limitSignIn()
    routing {
        signIn(services.signIn)
        signOut(services.accounts)
        vacancies(services.vacancies, services.runner)
        matches(services.matches, services.matchRunner)
        applications(services.applications)
        profile(services.profiles, services.accounts)
    }
}

/** What every endpoint needs, and the health check. */
internal fun Application.api(findSession: suspend (SessionKey) -> FoundSession?, isReady: suspend () -> Boolean) {
    install(CallId) {
        // The number is always ours: a number from the client could put any text into the logs.
        generate { UUID.randomUUID().toString() }
        replyToHeader(HttpHeaders.XRequestId)
    }
    install(CallLogging) {
        disableDefaultColors()
        callIdMdc("request")
        // The path only: query parameters may hold personal data.
        format { call -> "${call.request.httpMethod.value} ${call.request.path()} ${call.response.status()?.value}" }
    }
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true
                // `not_stated` is an answer, so it is sent. A field without a value is not.
                encodeDefaults = true
                explicitNulls = false
            },
        )
    }
    installErrors()
    requireSession(findSession)

    routing {
        get(HEALTH) {
            if (isReady()) call.respond(Health("ok")) else call.respondError(ErrorCode.UNAVAILABLE)
        }
    }
}

@Serializable
private data class Health(
    val status: String,
)

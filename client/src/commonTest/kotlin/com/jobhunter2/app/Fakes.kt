package com.jobhunter2.app

import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.Application
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.api.Applications
import com.jobhunter2.api.VacancyStatus
import com.jobhunter2.api.VacancySummary
import com.jobhunter2.app.data.api.JobHunterApi
import com.jobhunter2.app.data.outbox.OutgoingDao
import com.jobhunter2.app.data.outbox.OutgoingRow
import com.jobhunter2.app.data.outbox.RoomOutbox
import com.jobhunter2.app.data.profile.OldAnswers
import com.jobhunter2.app.data.profile.ServerProfileRepository
import com.jobhunter2.app.data.storage.ApplicationDao
import com.jobhunter2.app.data.storage.ListRefresh
import com.jobhunter2.app.data.storage.OpenApplicationRow
import com.jobhunter2.app.data.storage.PendingChange
import com.jobhunter2.app.data.storage.RoomApplicationRepository
import com.jobhunter2.app.data.storage.SavedAnalysis
import com.jobhunter2.app.data.storage.SavedApplicationRow
import com.jobhunter2.app.domain.AppResume
import com.jobhunter2.app.domain.Looks
import com.jobhunter2.app.domain.account.Account
import com.jobhunter2.app.domain.account.DataDeletion
import com.jobhunter2.app.domain.account.GoogleAccounts
import com.jobhunter2.app.domain.account.SessionStore
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.domain.outbox.SendingSchedule
import com.jobhunter2.app.domain.profile.ProfileRepository
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock
import kotlin.time.Instant

const val SESSION = "0123456789abcdef0123456789ab7f3a"

val CRITERIA =
    Criteria(setOf(WorkMode.REMOTE), setOf(ContractType.B2B), LanguageSkill.UP_TO_B1, LanguageSkill.B2)

/** An answer of the server with [CRITERIA] and without a CV. */
const val PROFILE =
    """{"criteria":{"work_modes":["remote"],"contracts":["b2b"],"polish":"up_to_b1","english":"b2"},""" +
        """"updated_at":"2026-12-25T10:00:00Z"}"""

const val ACCOUNT = "01a2adae-1eff-770f-b241-f5c1cd6314d6"

class FakeSessionStore(
    session: String? = SESSION,
    owner: String? = ACCOUNT.takeIf { session != null },
) : SessionStore {
    override val session = MutableStateFlow(session)
    override val owner = MutableStateFlow(owner)

    override suspend fun save(session: String, owner: String) {
        this.owner.value = owner
        this.session.value = session
    }

    override suspend fun deleteSession() {
        session.value = null
    }

    override suspend fun clear() {
        session.value = null
        owner.value = null
    }
}

/** Remembers the requests, the answers come from [answer]. */
class FakeServer(
    dispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
    var answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
) {
    val requests = mutableListOf<HttpRequestData>()
    private val engine =
        MockEngine(
            MockEngineConfig().apply {
                this.dispatcher = dispatcher
                addHandler { request ->
                    requests += request
                    answer(request)
                }
            },
        )

    fun api(sessions: SessionStore = FakeSessionStore()) = JobHunterApi("https://server.example", sessions, engine)
}

fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
    respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

/** The table without a database. The real one is tested on a phone. */
class FakeOutgoingDao : OutgoingDao {
    val rows = MutableStateFlow(emptyList<OutgoingRow>())

    override suspend fun insert(outgoing: OutgoingRow) {
        check(rows.value.none { it.key == outgoing.key })
        rows.value += outgoing
    }

    override suspend fun update(outgoing: OutgoingRow) {
        rows.value = rows.value.map { if (it.key == outgoing.key) outgoing else it }
    }

    override suspend fun delete(key: String) {
        rows.value = rows.value.filter { it.key != key }
    }

    override suspend fun deleteSentBefore(time: Long) {
        rows.value = rows.value.filterNot { it.status == OutgoingStatus.SENT && it.createdAt < time }
    }

    override suspend fun find(key: String) = rows.value.find { it.key == key }

    override fun watch(key: String) = rows.map { all -> all.find { it.key == key } }.distinctUntilChanged()

    override suspend fun unsent() = rows.value.filter { it.status != OutgoingStatus.SENT }

    override fun watchUnsent() = rows.map { unsent().reversed() }
}

fun time(text: String) = Instant.parse(text)

/** A row of the list as the server sends it. */
fun row(
    id: String,
    status: ApplicationStatus = ApplicationStatus.DECIDING,
    createdAt: String = "2026-12-20T10:00:00Z",
    changedAt: String = createdAt,
    step: String? = null,
    vacancy: VacancyStatus = VacancyStatus.DONE,
) = ApplicationSummary(
    id = id,
    application = Application(status, time(changedAt), step?.let(LocalDate::parse)),
    vacancy =
        VacancySummary(
            status = vacancy,
            verdict = Verdict.FIT.takeIf { vacancy == VacancyStatus.DONE },
            createdAt = time(createdAt),
        ),
)

/** The answer of `GET /applications`. */
fun list(vararg rows: ApplicationSummary) = Json.encodeToString(Applications(rows.toList()))

/** The tables without a database. The logic of [ApplicationDao] is the real one, only the queries are not. */
class FakeApplicationDao : ApplicationDao {
    val rows = MutableStateFlow(emptyMap<String, SavedApplicationRow>())
    val analyses = MutableStateFlow(emptyMap<String, SavedAnalysis>())
    val changes = MutableStateFlow(emptyList<PendingChange>())
    val refresh = MutableStateFlow<ListRefresh?>(null)
    private var lastNumber = 0L

    override fun watchAll() = rows.map { it.values.toList() }

    override fun watchRefresh() = refresh.map { it?.time }

    override fun watch(id: String) =
        combine(rows, analyses) { rows, analyses ->
            rows[id]?.let {
                OpenApplicationRow(
                    it.summary,
                    analyses[id]?.vacancy,
                    analyses[id]?.isOutdated,
                    it.remindedOn,
                )
            }
        }.distinctUntilChanged()

    override suspend fun changes() = changes.value

    override suspend fun all() = rows.value.values.toList()

    override suspend fun setReminded(id: String, date: LocalDate) {
        rows.value = rows.value.mapValues { if (it.key == id) it.value.copy(remindedOn = date) else it.value }
    }

    override suspend fun find(id: String) = rows.value[id]

    override suspend fun analysis(id: String) = analyses.value[id]

    override suspend fun analyses() = analyses.value.values.toList()

    override suspend fun insertApplications(rows: List<SavedApplicationRow>) {
        this.rows.value += rows.associateBy { it.id }
    }

    override suspend fun insertAnalysis(row: SavedAnalysis) {
        analyses.value += row.id to row
    }

    override suspend fun insertChange(change: PendingChange) {
        changes.value += change.copy(number = ++lastNumber)
    }

    override suspend fun insertRefresh(refresh: ListRefresh) {
        this.refresh.value = refresh
    }

    override suspend fun deleteApplications() {
        rows.value = emptyMap()
    }

    override suspend fun deleteApplication(id: String) {
        rows.value -= id
    }

    override suspend fun deleteAnalysis(id: String) {
        analyses.value -= id
    }

    override suspend fun deleteLostAnalyses() {
        analyses.value = analyses.value.filterKeys { it in rows.value }
    }

    override suspend fun deleteChanges(id: String) {
        changes.value = changes.value.filter { it.applicationId != id }
    }

    override suspend fun deleteChange(number: Long) {
        changes.value = changes.value.filter { it.number != number }
    }

    override suspend fun outdateApplications() {
        rows.value = rows.value.mapValues { it.value.copy(isOutdated = true) }
    }

    override suspend fun outdateAnalyses() {
        analyses.value = analyses.value.mapValues { it.value.copy(isOutdated = true) }
    }
}

/** Counts how often a new profile has made the answers on the phone old. */
class FakeOldAnswers : OldAnswers {
    var newCriteria = 0
        private set
    var newCvs = 0
        private set

    override suspend fun criteriaSaved() {
        newCriteria++
    }

    override suspend fun cvSaved() {
        newCvs++
    }
}

/** The work of the app that lives longer than a screen. It ends with the test. */
fun TestScope.appScope(dispatcher: CoroutineContext) = CoroutineScope(backgroundScope.coroutineContext + dispatcher)

fun TestScope.repository(
    server: FakeServer,
    dispatcher: CoroutineContext,
    dao: ApplicationDao = FakeApplicationDao(),
    sessions: SessionStore = FakeSessionStore(),
    clock: Clock = Clock.System,
    clearTables: suspend () -> Unit = { error("Nobody may empty the tables here") },
    schedule: SendingSchedule = SendingSchedule {},
) = RoomApplicationRepository(dao, server.api(sessions), appScope(dispatcher), schedule, clearTables, clock)

/** The same objects as in the app, over the tables of the test. */
class FakePhone(
    test: TestScope,
    server: FakeServer,
    dispatcher: CoroutineContext,
    outgoing: FakeOutgoingDao,
    saved: FakeApplicationDao,
    sessions: SessionStore,
    google: GoogleAccounts = FakeGoogleAccounts(),
    isOnline: () -> Boolean = { true },
) {
    private val scope = test.appScope(dispatcher)
    private val api = server.api(sessions)
    val applications =
        test.repository(server, dispatcher, saved, sessions, clearTables = { clearTables(outgoing, saved) })
    val outbox: Outbox = RoomOutbox(outgoing, api, applications, scope, isOnline, {})
    val profiles: ProfileRepository = ServerProfileRepository(api, applications)
    val account =
        Account(sessions, api, profiles, google, outbox, applications, scope, AppResume(Looks(), applications, outbox))
    val deletion = DataDeletion(profiles, applications, outbox, scope, sessions, account)
}

/** The same as `AppDatabase.clear` on a phone. */
fun clearTables(outgoing: FakeOutgoingDao, applications: FakeApplicationDao) {
    outgoing.rows.value = emptyList()
    applications.rows.value = emptyMap()
    applications.analyses.value = emptyMap()
    applications.changes.value = emptyList()
    applications.refresh.value = null
}

/** ViewModels start their work on the main thread, here it is the test one with virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
fun viewModelTest(test: suspend TestScope.(CoroutineDispatcher) -> Unit) =
    runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            test(dispatcher)
        } finally {
            Dispatchers.resetMain()
        }
    }

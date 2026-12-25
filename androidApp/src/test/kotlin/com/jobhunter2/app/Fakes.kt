package com.jobhunter2.app

import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.connection.TokenStore
import com.jobhunter2.app.outbox.Outgoing
import com.jobhunter2.app.outbox.OutgoingDao
import com.jobhunter2.app.outbox.OutgoingStatus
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

const val TOKEN = "0123456789abcdef0123456789ab7f3a"

val CRITERIA =
    Criteria(setOf(WorkMode.REMOTE), setOf(ContractType.B2B), LanguageSkill.UP_TO_B1, LanguageSkill.B2)

/** An answer of the server with [CRITERIA] and without a CV. */
const val PROFILE =
    """{"criteria":{"work_modes":["remote"],"contracts":["b2b"],"polish":"up_to_b1","english":"b2"},""" +
        """"updated_at":"2026-12-25T10:00:00Z"}"""

class FakeTokenStore(
    token: String? = TOKEN,
) : TokenStore {
    override val token = MutableStateFlow(token)

    override suspend fun save(token: String) {
        this.token.value = token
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

    fun api(tokens: TokenStore = FakeTokenStore()) = JobHunterApi("https://server.example", tokens, engine)
}

fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
    respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

/** The table without a database. The real one is tested on a phone. */
class FakeOutgoingDao : OutgoingDao {
    val rows = MutableStateFlow(emptyList<Outgoing>())

    override suspend fun insert(outgoing: Outgoing) {
        check(rows.value.none { it.key == outgoing.key })
        rows.value += outgoing
    }

    override suspend fun update(outgoing: Outgoing) {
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

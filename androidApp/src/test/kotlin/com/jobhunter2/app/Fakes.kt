package com.jobhunter2.app

import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.connection.TokenStore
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
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

const val TOKEN = "0123456789abcdef0123456789ab7f3a"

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

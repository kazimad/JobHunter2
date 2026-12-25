package com.jobhunter2.app.connection

import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.FakeTokenStore
import com.jobhunter2.app.PROFILE
import com.jobhunter2.app.TOKEN
import com.jobhunter2.app.json
import com.jobhunter2.app.viewModelTest
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Spec 004, AC-21. */
class ConnectionViewModelTest {
    @Test
    fun `a good token is saved without the spaces around it`() =
        viewModelTest {
            val tokens = FakeTokenStore(null)
            val server = FakeServer { json("""{"code":"not_found"}""", HttpStatusCode.NotFound) }
            var connected = 0
            val viewModel = ConnectionViewModel(server.api(tokens), tokens, onConnected = { connected++ })
            viewModel.onIntent(ConnectionIntent.Connect(" $TOKEN\n"))
            assertEquals(
                ConnectionState(answer = ConnectionAnswer.Connected("7f3a", needsCriteria = true)),
                viewModel.state.value,
            )
            assertEquals(TOKEN, tokens.token.value)
            assertEquals(1, connected)
            assertEquals("Bearer $TOKEN", server.requests.single().headers[HttpHeaders.Authorization])
        }

    /** Spec 004, AC-35. A profile that this version cannot read is there, so the form must not open over it. */
    @Test
    fun `only a user without criteria has to fill them in`() =
        viewModelTest {
            val cvOnly = """{"cv":"Android developer","updated_at":"2026-12-25T10:00:00Z"}"""
            val unknown = """{"criteria":{"work_modes":["on_the_moon"]},"updated_at":"2026-12-25T10:00:00Z"}"""
            for ((profile, needsCriteria) in listOf(PROFILE to false, cvOnly to true, unknown to false)) {
                val tokens = FakeTokenStore(null)
                val viewModel = ConnectionViewModel(FakeServer { json(profile) }.api(tokens), tokens, onConnected = { })
                viewModel.onIntent(ConnectionIntent.Connect(TOKEN))
                assertEquals(ConnectionAnswer.Connected("7f3a", needsCriteria), viewModel.state.value.answer)
                assertEquals(TOKEN, tokens.token.value)
            }
        }

    @Test
    fun `a wrong token does not replace the saved one`() =
        viewModelTest {
            val tokens = FakeTokenStore("the-one-that-works")
            val server = FakeServer { json("""{"code":"unauthorized"}""", HttpStatusCode.Unauthorized) }
            val viewModel =
                ConnectionViewModel(server.api(tokens), tokens, onConnected = { error("There is no new token") })
            viewModel.onIntent(ConnectionIntent.Connect(TOKEN))
            assertEquals(ConnectionAnswer.WrongToken, viewModel.state.value.answer)
            assertEquals("the-one-that-works", tokens.token.value)

            viewModel.onIntent(ConnectionIntent.Edit)
            assertNull(viewModel.state.value.answer)
        }

    @Test
    fun `a silent server is not a wrong token`() =
        viewModelTest {
            val tokens = FakeTokenStore(null)
            val api = FakeServer { throw IOException("no network") }.api(tokens)
            val viewModel = ConnectionViewModel(api, tokens, onConnected = { error("There is no new token") })
            viewModel.onIntent(ConnectionIntent.Connect(TOKEN))
            assertEquals(ConnectionAnswer.ServerSilent, viewModel.state.value.answer)
            assertNull(tokens.token.value)
        }

    @Test
    fun `an intent does not show the token`() = assertFalse(TOKEN in ConnectionIntent.Connect(TOKEN).toString())
}

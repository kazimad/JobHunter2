package com.jobhunter2.app.profile

import com.jobhunter2.app.CRITERIA
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.FakeTokenStore
import com.jobhunter2.app.PROFILE
import com.jobhunter2.app.TOKEN
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.json
import com.jobhunter2.app.profile.ProfileState.Connection
import com.jobhunter2.app.profile.ProfileState.Saved
import com.jobhunter2.app.viewModelTest
import io.ktor.http.HttpStatusCode
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

/** Spec 004, AC-38. */
class ProfileViewModelTest {
    @Test
    fun `shows what the server has every time it opens`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json("""{"code":"not_found"}""", HttpStatusCode.NotFound) }
            val viewModel = ProfileViewModel(server.api(), FakeTokenStore())
            viewModel.onIntent(ProfileIntent.Shown)
            val connected = Connection.Token("7f3a")
            assertEquals(ProfileState(connected, Saved(null, hasCv = false)), viewModel.state.value)

            server.answer = { json(PROFILE.dropLast(1) + ""","cv":"Android developer"}""") }
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(ProfileState(connected, Saved(CRITERIA, hasCv = true)), viewModel.state.value)

            // What the server said before is still true without a network.
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(ProfileState(connected, Saved(CRITERIA, hasCv = true)), viewModel.state.value)
        }

    @Test
    fun `without an answer it says so`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { throw IOException("no network") }
            val viewModel = ProfileViewModel(server.api(), FakeTokenStore())
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(null to ApiFailure.ServerSilent, viewModel.state.value.let { it.saved to it.failure })
        }

    @Test
    fun `without a token there is no error`() =
        viewModelTest { dispatcher ->
            val tokens = FakeTokenStore(null)
            val viewModel = ProfileViewModel(FakeServer(dispatcher) { json(PROFILE) }.api(tokens), tokens)
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(ProfileState(Connection.None), viewModel.state.value)
            tokens.save(TOKEN)
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(ProfileState(Connection.Token("7f3a"), Saved(CRITERIA, hasCv = false)), viewModel.state.value)
        }
}

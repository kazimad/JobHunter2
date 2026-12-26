package com.jobhunter2.app.profile

import com.jobhunter2.app.CRITERIA
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.FakeTokenStore
import com.jobhunter2.app.PROFILE
import com.jobhunter2.app.TOKEN
import com.jobhunter2.app.api.ApiFailure
import com.jobhunter2.app.json
import com.jobhunter2.app.profile.ProfileState.Connection
import com.jobhunter2.app.profile.ProfileState.Deletion
import com.jobhunter2.app.profile.ProfileState.Saved
import com.jobhunter2.app.viewModelTest
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Spec 004, AC-38, AC-43 and FR-23. */
class ProfileViewModelTest {
    private val tokens = FakeTokenStore()
    private val vacancies = MutableStateFlow(0)
    private var answers = 0
    private var deletion: suspend () -> ApiFailure? = { error("Nobody asked to delete") }

    private fun viewModel(server: FakeServer) =
        ProfileViewModel(server.api(tokens), tokens, vacancies) {
            answers++
            deletion()
        }

    @Test
    fun `shows what the server has every time it opens`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json("""{"code":"not_found"}""", HttpStatusCode.NotFound) }
            val viewModel = viewModel(server)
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
            val viewModel = viewModel(server)
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(null to ApiFailure.ServerSilent, viewModel.state.value.let { it.saved to it.failure })
        }

    @Test
    fun `without a token there is no error`() =
        viewModelTest { dispatcher ->
            tokens.delete()
            val viewModel = viewModel(FakeServer(dispatcher) { json(PROFILE) })
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(ProfileState(Connection.None), viewModel.state.value)
            tokens.save(TOKEN)
            viewModel.onIntent(ProfileIntent.Shown)
            assertEquals(ProfileState(Connection.Token("7f3a"), Saved(CRITERIA, hasCv = false)), viewModel.state.value)
        }

    @Test
    fun `ac43 nothing is deleted without an answer`() =
        viewModelTest { dispatcher ->
            val viewModel = viewModel(FakeServer(dispatcher) { json(PROFILE) })
            vacancies.value = 21
            viewModel.onIntent(ProfileIntent.DeleteEverything)
            assertNull(viewModel.state.value.deletion)
            viewModel.onIntent(ProfileIntent.AskToDelete)
            assertEquals(21 to Deletion.Asking(), viewModel.state.value.let { it.vacancies to it.deletion })
            viewModel.onIntent(ProfileIntent.KeepEverything)
            assertNull(viewModel.state.value.deletion)
            assertEquals(0, answers)
        }

    @Test
    fun `ac27 a failure stays in the question and the next try works`() =
        viewModelTest { dispatcher ->
            val viewModel = viewModel(FakeServer(dispatcher) { json(PROFILE) })
            viewModel.onIntent(ProfileIntent.Shown)
            viewModel.onIntent(ProfileIntent.AskToDelete)
            deletion = { ApiFailure.ServerSilent }
            viewModel.onIntent(ProfileIntent.DeleteEverything)
            assertEquals(Deletion.Asking(ApiFailure.ServerSilent), viewModel.state.value.deletion)
            assertNotNull(viewModel.state.value.saved)

            val gate = CompletableDeferred<Unit>()
            deletion = {
                gate.await()
                tokens.delete()
                null
            }
            viewModel.onIntent(ProfileIntent.DeleteEverything)
            // The second tap and "Back" come too late.
            viewModel.onIntent(ProfileIntent.DeleteEverything)
            viewModel.onIntent(ProfileIntent.KeepEverything)
            assertEquals(Deletion.Running to 2, viewModel.state.value.deletion to answers)
            gate.complete(Unit)
            assertEquals(ProfileState(Connection.None, deletion = Deletion.Done), viewModel.state.value)

            tokens.save(TOKEN)
            assertNull(viewModel.state.value.deletion)
        }

    @Test
    fun `an old answer does not come back after the deletion`() =
        viewModelTest { dispatcher ->
            val gate = CompletableDeferred<Unit>()
            val viewModel =
                viewModel(
                    FakeServer(dispatcher) {
                        gate.await()
                        json(PROFILE)
                    },
                )
            viewModel.onIntent(ProfileIntent.Shown)
            viewModel.onIntent(ProfileIntent.AskToDelete)
            deletion = { null }
            viewModel.onIntent(ProfileIntent.DeleteEverything)
            gate.complete(Unit)
            assertNull(viewModel.state.value.saved)
        }
}

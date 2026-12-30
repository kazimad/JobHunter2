package com.jobhunter2.app.presentation.profile

import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.app.CRITERIA
import com.jobhunter2.app.FakeOldAnswers
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.PROFILE
import com.jobhunter2.app.data.profile.ServerProfileRepository
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.json
import com.jobhunter2.app.viewModelTest
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Spec 004, FR-4 to FR-6 and FR-11. */
class CriteriaViewModelTest {
    private val answers = FakeOldAnswers()

    private fun changed(verdicts: Int) = PROFILE.dropLast(1) + ""","changed_verdicts":$verdicts}"""

    /** AC-1 and AC-35. */
    @Test
    fun `the first criteria close the form`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json("""{"code":"not_found"}""", HttpStatusCode.NotFound) }
            val viewModel = CriteriaViewModel(ServerProfileRepository(server.api(), answers))
            viewModel.onIntent(CriteriaIntent.Load)
            assertEquals(CriteriaState(isLoaded = true), viewModel.state.value)

            server.answer = { json(changed(2)) }
            viewModel.onIntent(CriteriaIntent.Save(CRITERIA))
            assertTrue(viewModel.state.value.isDone)
            assertEquals(1, answers.newCriteria)
        }

    @Test
    fun `later the form stays and tells how many verdicts changed`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(PROFILE) }
            val viewModel = CriteriaViewModel(ServerProfileRepository(server.api(), answers))
            viewModel.onIntent(CriteriaIntent.Load)
            assertEquals(CRITERIA, viewModel.state.value.saved)

            server.answer = { json(changed(3)) }
            viewModel.onIntent(CriteriaIntent.Save(CRITERIA.copy(workModes = setOf(WorkMode.OFFICE))))
            assertEquals(3, viewModel.state.value.changedVerdicts)
            assertFalse(viewModel.state.value.isDone)
            viewModel.onIntent(CriteriaIntent.Edit)
            assertNull(viewModel.state.value.changedVerdicts)

            // Coming back to the screen does not replace what the user enters.
            viewModel.onIntent(CriteriaIntent.Load)
            assertEquals(2, server.requests.size)
        }

    /** AC-13. The answer can be lost after the server saved everything, so the same save must be possible again. */
    @Test
    fun `without an answer nothing is saved and the user can try again`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { json(PROFILE) }
            val viewModel = CriteriaViewModel(ServerProfileRepository(server.api(), answers))
            viewModel.onIntent(CriteriaIntent.Load)
            server.answer = { throw IOException("no network") }
            viewModel.onIntent(CriteriaIntent.Save(CRITERIA))
            assertEquals(ApiFailure.ServerSilent, viewModel.state.value.failure)
            assertEquals(0 to false, answers.newCriteria to viewModel.state.value.isBusy)
            // A rotation must not hide that nothing is saved.
            viewModel.onIntent(CriteriaIntent.Load)
            assertEquals(ApiFailure.ServerSilent, viewModel.state.value.failure)

            server.answer = { json(changed(0)) }
            viewModel.onIntent(CriteriaIntent.Save(CRITERIA))
            assertEquals(null to 0, viewModel.state.value.let { it.failure to it.changedVerdicts })
            assertEquals(1, answers.newCriteria)
        }

    @Test
    fun `there is no empty form before the server answers`() =
        viewModelTest { dispatcher ->
            val server = FakeServer(dispatcher) { throw IOException("no network") }
            val viewModel = CriteriaViewModel(ServerProfileRepository(server.api(), answers))
            viewModel.onIntent(CriteriaIntent.Load)
            assertEquals(CriteriaState(failure = ApiFailure.ServerSilent), viewModel.state.value)
            server.answer = { json(PROFILE) }
            viewModel.onIntent(CriteriaIntent.Load)
            assertEquals(CriteriaState(isLoaded = true, saved = CRITERIA), viewModel.state.value)
        }

    @Test
    fun `a second tap does not save twice`() =
        viewModelTest { dispatcher ->
            val answer = CompletableDeferred<Unit>()
            val server = FakeServer(dispatcher) { json(PROFILE) }
            val viewModel = CriteriaViewModel(ServerProfileRepository(server.api(), answers))
            viewModel.onIntent(CriteriaIntent.Load)
            server.answer = {
                answer.await()
                json(changed(1))
            }
            repeat(2) { viewModel.onIntent(CriteriaIntent.Save(CRITERIA)) }
            answer.complete(Unit)
            assertEquals(1, server.requests.count { it.method == HttpMethod.Put })
            assertEquals(1, answers.newCriteria)
        }
}

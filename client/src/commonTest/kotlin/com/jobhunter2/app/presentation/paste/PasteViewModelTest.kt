package com.jobhunter2.app.presentation.paste

import com.jobhunter2.app.FakeOutgoingDao
import com.jobhunter2.app.FakeServer
import com.jobhunter2.app.appScope
import com.jobhunter2.app.data.outbox.OutgoingRow
import com.jobhunter2.app.data.outbox.RoomOutbox
import com.jobhunter2.app.domain.outbox.Outbox
import com.jobhunter2.app.domain.outbox.OutgoingStatus
import com.jobhunter2.app.json
import com.jobhunter2.app.repository
import com.jobhunter2.app.viewModelTest
import kotlinx.coroutines.test.TestScope
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PasteViewModelTest {
    private val dao = FakeOutgoingDao()

    @Test
    fun `a text is saved once even after a double tap`() =
        viewModelTest { dispatcher ->
            val viewModel = PasteViewModel(null, null, outbox(dispatcher))
            assertEquals(PasteState(draft = ""), viewModel.state.value)
            repeat(2) { viewModel.onIntent(PasteIntent.Submit("text")) }
            assertEquals(
                dao.rows.value
                    .single()
                    .key,
                assertNotNull(viewModel.state.value.savedKey),
            )
        }

    @Test
    fun `ac39 the refused text is in the field and the corrected one takes its place`() =
        viewModelTest { dispatcher ->
            dao.insert(OutgoingRow("old", "short", 0, OutgoingStatus.TEXT_TOO_SHORT))
            val viewModel = PasteViewModel("old", null, outbox(dispatcher))
            assertEquals(PasteState(draft = "short", problem = PasteProblem.TOO_SHORT), viewModel.state.value)
            viewModel.onIntent(PasteIntent.Edit)
            assertNull(viewModel.state.value.problem)
            viewModel.onIntent(PasteIntent.Submit("longer"))
            assertEquals(listOf(viewModel.state.value.savedKey), dao.rows.value.map { it.key })
        }

    @Test
    fun `the refused text can be deleted`() =
        viewModelTest { dispatcher ->
            dao.insert(OutgoingRow("old", "short", 0, OutgoingStatus.TEXT_TOO_SHORT))
            val viewModel = PasteViewModel("old", null, outbox(dispatcher))
            viewModel.onIntent(PasteIntent.Delete)
            assertTrue(viewModel.state.value.isDeleted)
            assertEquals(emptyList(), dao.rows.value)
        }

    @Test
    fun `a huge text stays in the field and is not saved`() =
        viewModelTest { dispatcher ->
            val viewModel = PasteViewModel(null, PasteProblem.NOTHING_SHARED, outbox(dispatcher))
            assertEquals(PasteProblem.NOTHING_SHARED, viewModel.state.value.problem)
            viewModel.onIntent(PasteIntent.Submit("x".repeat(40_001)))
            assertEquals(PasteState(draft = "", problem = PasteProblem.TOO_LONG), viewModel.state.value)
            assertEquals(emptyList(), dao.rows.value)
        }

    private fun TestScope.outbox(context: CoroutineContext): Outbox {
        val server = FakeServer { json("""{"id":"v1"}""") }
        return RoomOutbox(dao, server.api(), repository(server, context), appScope(context), { true }, { })
    }
}

package com.jobhunter2.app.applications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jobhunter2.app.outbox.Outbox
import com.jobhunter2.app.outbox.Outgoing
import com.jobhunter2.app.outbox.OutgoingStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class ApplicationsState(
    /** Null while the phone reads the database. */
    val unsent: List<UnsentRow>? = null,
)

data class UnsentRow(
    val key: String,
    val title: String,
    val status: OutgoingStatus,
)

/** Shows what is still on the phone. The applications from the server come with T29. */
class ApplicationsViewModel(
    outbox: Outbox,
) : ViewModel() {
    val state: StateFlow<ApplicationsState> =
        outbox.unsent
            .map { unsent -> ApplicationsState(unsent.map(::unsentRow)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ApplicationsState())
}

/** The server finds the real title later. Until then the first line says enough. */
internal fun unsentRow(outgoing: Outgoing) =
    UnsentRow(
        key = outgoing.key,
        title =
            outgoing.text
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
                .take(200),
        status = outgoing.status,
    )

package com.jobhunter2.app.domain

import com.jobhunter2.app.domain.applications.ApplicationRepository
import com.jobhunter2.app.domain.outbox.Outbox
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** How often the app has looked at its data anew. Another process can have changed them, and only a new query sees it (ADR-040). */
@Inject
@SingleIn(AppScope::class)
class Looks {
    private val mutableNumber = MutableStateFlow(0)
    val number: StateFlow<Int> = mutableNumber.asStateFlow()

    fun lookAgain() = mutableNumber.update { it + 1 }
}

/** The app is open again, or there is a new session: a good moment for everything that waits. */
@Inject
@SingleIn(AppScope::class)
class AppResume(
    private val looks: Looks,
    private val applications: ApplicationRepository,
    private val outbox: Outbox,
) {
    fun resume() {
        looks.lookAgain()
        applications.resume()
        outbox.resume()
    }
}

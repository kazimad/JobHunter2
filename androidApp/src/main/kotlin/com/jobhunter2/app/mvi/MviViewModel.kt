package com.jobhunter2.app.mvi

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * One screen: a [State] goes to the UI, an [Intent] comes back. Messages are part of the state too, there is no separate
 * stream of events: an event is lost when nobody listens, a state is not.
 */
abstract class MviViewModel<State : Any, Intent : Any>(
    initial: State,
) : ViewModel() {
    private val mutableState = MutableStateFlow(initial)
    val state: StateFlow<State> = mutableState.asStateFlow()

    abstract fun onIntent(intent: Intent)

    protected fun setState(change: State.() -> State) = mutableState.update(change)
}

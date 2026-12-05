package com.example.core.runtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The next reducer state plus any effects to run after publishing it. */
data class Transition<out S, out F>(val state: S, val effects: List<F>)

fun <S> S.only(): Transition<S, Nothing> = Transition(this, emptyList())

fun <S, F> S.with(vararg effects: F): Transition<S, F> = Transition(this, effects.toList())

/**
 * Serializes reducer calls in enqueue order. Effects run as independent children of the
 * event loop and can enqueue follow-up events through the same mailbox. Effect completion
 * order is not guaranteed. Cancel [scope] to stop the loop and its effects; unexpected
 * exceptions follow normal coroutine failure propagation.
 */
class FeatureRuntime<S, E, F>(
    initialState: S,
    scope: CoroutineScope,
    reducer: (S, E) -> Transition<S, F>,
    runEffect: suspend (effect: F, dispatch: (E) -> Boolean) -> Unit,
) {
    private val events = Channel<E>(Channel.UNLIMITED)
    private val mutableState = MutableStateFlow(initialState)
    val state: StateFlow<S> = mutableState.asStateFlow()

    private val eventLoop = scope.launch {
        for (event in events) {
            ensureActive()
            val transition = reducer(mutableState.value, event)
            mutableState.value = transition.state
            for (effect in transition.effects) {
                launch { runEffect(effect, ::dispatch) }
            }
        }
    }

    init {
        eventLoop.invokeOnCompletion { events.cancel() }
    }

    /** Queues an event without suspending; returns false if the runtime is no longer active. */
    fun dispatch(event: E): Boolean = eventLoop.isActive && events.trySend(event).isSuccess
}

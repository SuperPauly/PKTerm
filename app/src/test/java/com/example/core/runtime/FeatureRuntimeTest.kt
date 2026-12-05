package com.example.core.runtime

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FeatureRuntimeTest {

    @Test
    fun `processes dispatched events in FIFO order`() = runTest {
        val observed = mutableListOf<String>()
        val runtime = FeatureRuntime<List<String>, String, Nothing>(
            initialState = emptyList(),
            scope = backgroundScope,
            reducer = { state, event ->
                observed.add(event)
                (state + event).only()
            },
            runEffect = { _, _ -> },
        )

        assertTrue(runtime.dispatch("first"))
        assertTrue(runtime.dispatch("second"))
        assertTrue(runtime.dispatch("third"))
        advanceUntilIdle()

        assertEquals(listOf("first", "second", "third"), observed)
        assertEquals(listOf("first", "second", "third"), runtime.state.value)
    }

    @Test
    fun `effect dispatches follow-up events back into the serialized loop`() = runTest {
        val runtime = FeatureRuntime<List<String>, String, String>(
            initialState = emptyList(),
            scope = backgroundScope,
            reducer = { state, event ->
                when (event) {
                    "start" -> (state + event).with("fetch")
                    else -> (state + event).only()
                }
            },
            runEffect = { effect, dispatch ->
                assertTrue(dispatch("$effect-done"))
            },
        )

        assertTrue(runtime.dispatch("start"))
        advanceUntilIdle()

        assertEquals(listOf("start", "fetch-done"), runtime.state.value)
    }

    @Test
    fun `runs emitted effects concurrently without blocking subsequent events`() = runTest {
        val startedFirst = CompletableDeferred<Unit>()
        val startedSecond = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val releaseSecond = CompletableDeferred<Unit>()

        val runtime = FeatureRuntime<List<String>, String, String>(
            initialState = emptyList(),
            scope = backgroundScope,
            reducer = { state, event ->
                when (event) {
                    "kickoff" -> (state + event).with("fx1", "fx2")
                    else -> (state + event).only()
                }
            },
            runEffect = { effect, dispatch ->
                when (effect) {
                    "fx1" -> {
                        startedFirst.complete(Unit)
                        releaseFirst.await()
                    }
                    "fx2" -> {
                        startedSecond.complete(Unit)
                        releaseSecond.await()
                    }
                }
                assertTrue(dispatch("$effect-finished"))
            },
        )

        assertTrue(runtime.dispatch("kickoff"))
        runCurrent()

        assertTrue(startedFirst.isCompleted)
        assertTrue(startedSecond.isCompleted)
        assertTrue(runtime.dispatch("while-blocked"))
        runCurrent()
        assertEquals(listOf("kickoff", "while-blocked"), runtime.state.value)

        releaseSecond.complete(Unit)
        releaseFirst.complete(Unit)
        advanceUntilIdle()

        assertEquals(
            setOf("kickoff", "while-blocked", "fx1-finished", "fx2-finished"),
            runtime.state.value.toSet(),
        )
    }

    @Test
    fun `cancelling runtime scope cancels running effects and rejects future dispatches`() = runTest {
        val effectStarted = CompletableDeferred<Unit>()
        val effectCancelled = CompletableDeferred<Unit>()
        val childScope = TestScope(StandardTestDispatcher(testScheduler))

        val runtime = FeatureRuntime<Int, String, String>(
            initialState = 0,
            scope = childScope,
            reducer = { state, event ->
                when (event) {
                    "run" -> (state + 1).with("long-running")
                    else -> (state + 1).only()
                }
            },
            runEffect = { _, _ ->
                effectStarted.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    effectCancelled.complete(Unit)
                }
            },
        )

        assertTrue(runtime.dispatch("run"))
        childScope.runCurrent()
        assertTrue(effectStarted.isCompleted)

        childScope.cancel()
        childScope.advanceUntilIdle()

        assertTrue(effectCancelled.isCompleted)
        assertFalse(runtime.dispatch("after-cancel"))
        assertEquals(1, runtime.state.value)
    }

    @Test
    fun `effect throwing CancellationException cancels only that effect without swallowing`() = runTest {
        val cancelledEffect = CompletableDeferred<Unit>()
        var abortCompletedNormally = false

        val runtime = FeatureRuntime<List<String>, String, String>(
            initialState = emptyList(),
            scope = backgroundScope,
            reducer = { state, event ->
                when (event) {
                    "trigger" -> (state + event).with("abort", "survivor")
                    else -> (state + event).only()
                }
            },
            runEffect = { effect, dispatch ->
                if (effect == "abort") {
                    try {
                        coroutineScope { cancel() }
                        abortCompletedNormally = true
                    } finally {
                        cancelledEffect.complete(Unit)
                    }
                } else {
                    cancelledEffect.await()
                    assertTrue(dispatch("survivor-ok"))
                }
            },
        )

        assertTrue(runtime.dispatch("trigger"))
        advanceUntilIdle()

        assertTrue(cancelledEffect.isCompleted)
        assertFalse(abortCompletedNormally)
        assertEquals(listOf("trigger", "survivor-ok"), runtime.state.value)
    }
}

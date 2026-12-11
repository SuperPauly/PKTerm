package com.example.ui.terminal

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class OscEventBusTest {
    @Test
    fun `emit delivers event to subscribers of the same bus`() = runBlocking {
        val bus = OscEventBus()
        val event = TerminalOscNotification(
            oscCode = 9,
            title = "t",
            message = "m",
            uri = null,
            clipboardText = null,
            sessionTitle = null,
            isErrorState = false,
            isTaskCompletion = false,
        )
        val received = async(start = CoroutineStart.UNDISPATCHED) { bus.events.first() }
        bus.emit(null, event)
        assertEquals(event, received.await())
    }
}

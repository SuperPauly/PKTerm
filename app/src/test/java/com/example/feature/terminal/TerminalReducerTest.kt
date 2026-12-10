package com.example.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalReducerTest {
    @Test
    fun `closing the last tab requests saved sessions once`() {
        val open = TerminalReducer.reduce(TerminalState(), TerminalEvent.TabsAvailable(true))
        val closed = TerminalReducer.reduce(open.state, TerminalEvent.TabsAvailable(false))
        val duplicate = TerminalReducer.reduce(closed.state, TerminalEvent.TabsAvailable(false))

        assertEquals(TerminalEffect.OpenSavedSessions, closed.effect)
        assertEquals(null, duplicate.effect)
    }

    @Test
    fun `opening terminal with no tabs requests saved sessions`() {
        val transition = TerminalReducer.reduce(TerminalState(), TerminalEvent.TabsAvailable(false))

        assertEquals(TerminalEffect.OpenSavedSessions, transition.effect)
    }
}

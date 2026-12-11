package com.example.feature.terminal

import com.example.ui.components.ModifierLatchState
import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalModifierLatchesTest {
    @Test
    fun `state mirrors machine only after sync`() {
        val latches = TerminalModifierLatches()
        latches.machine.tapCtrl(0L)
        assertEquals(ModifierLatchState.OFF, latches.ctrl)
        latches.sync()
        assertEquals(ModifierLatchState.LATCHED, latches.ctrl)
        latches.machine.consumeAfterKeyPress()
        latches.sync()
        assertEquals(ModifierLatchState.OFF, latches.ctrl)
    }

    @Test
    fun `locked modifier survives key consumption`() {
        val latches = TerminalModifierLatches()
        latches.machine.tapShift(0L)
        latches.machine.tapShift(100L)
        latches.machine.consumeAfterKeyPress()
        latches.sync()
        assertEquals(ModifierLatchState.LOCKED, latches.shift)
        assertEquals(ModifierLatchState.OFF, latches.alt)
    }
}

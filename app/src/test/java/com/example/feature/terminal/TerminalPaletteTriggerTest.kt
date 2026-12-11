package com.example.feature.terminal

import com.example.data.shortcuts.CommandPaletteTriggerConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalPaletteTriggerTest {
    @Test
    fun `IME honors all configured modifiers and rejects pasted text`() {
        val config = CommandPaletteTriggerConfig(requiresAlt = true, requiresShift = true)
        assertTrue(config.matchesTerminalImeShortcut("p", ctrl = true, alt = true, shift = true))
        assertFalse(config.matchesTerminalImeShortcut("p", ctrl = true, alt = false, shift = true))
        assertFalse(config.matchesTerminalImeShortcut("p", ctrl = true, alt = true, shift = false))
        assertFalse(config.matchesTerminalImeShortcut("pp", ctrl = true, alt = true, shift = true))
    }

    @Test
    fun `keybar preserves Ctrl-only modifier matching and default key`() {
        val config = CommandPaletteTriggerConfig(requiresAlt = true, requiresShift = true, shortcutKey = "")
        assertTrue(config.matchesTerminalKeybarShortcut('p'.code, ctrl = true))
        assertFalse(config.matchesTerminalKeybarShortcut('p'.code, ctrl = false))
        assertFalse(config.copy(keyboardShortcutEnabled = false).matchesTerminalKeybarShortcut('p'.code, ctrl = true))
    }
}

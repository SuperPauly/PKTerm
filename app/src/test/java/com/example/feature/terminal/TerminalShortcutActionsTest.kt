package com.example.feature.terminal

import com.example.data.shortcuts.InAppActionId
import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalShortcutActionsTest {
    @Test
    fun `maps exactly the four terminal-owned in-app actions`() {
        val actions = terminalShortcutActions { }
        assertEquals(
            setOf(
                InAppActionId.SPLIT_TERMINAL,
                InAppActionId.SEARCH_SCROLLBACK,
                InAppActionId.VOICE_PROMPT_COMPOSER,
                InAppActionId.CLEAR_TERMINAL,
            ),
            actions.keys,
        )
    }

    @Test
    fun `invoking an action reports the matching terminal action`() {
        val ran = mutableListOf<TerminalShortcutAction>()
        val actions = terminalShortcutActions { ran += it }
        actions.getValue(InAppActionId.CLEAR_TERMINAL)()
        actions.getValue(InAppActionId.SPLIT_TERMINAL)()
        assertEquals(listOf(TerminalShortcutAction.CLEAR, TerminalShortcutAction.SPLIT), ran)
    }

    @Test
    fun `every terminal-only in-app action is handled by the terminal`() {
        val handled = TerminalShortcutAction.entries.map { it.id }.toSet()
        assertEquals(InAppActionId.entries.filter { it.terminalOnly }.toSet(), handled)
    }
}

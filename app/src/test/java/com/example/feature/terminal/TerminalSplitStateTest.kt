package com.example.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalSplitStateTest {
    @Test
    fun `starts unsplit`() {
        val split = TerminalSplitState()
        assertEquals(SplitPaneLayout.NONE, split.layout)
        assertNull(split.secondaryTabId)
    }

    @Test
    fun `cycles layouts and keeps the chosen secondary tab`() {
        val split = TerminalSplitState()
        split.cycle(listOf("a", "b"), "a")
        assertEquals(SplitPaneLayout.HORIZONTAL, split.layout)
        assertEquals("b", split.secondaryTabId)
        split.cycle(listOf("a", "b"), "a")
        assertEquals(SplitPaneLayout.VERTICAL, split.layout)
        split.cycle(listOf("a", "b"), "a")
        assertEquals(SplitPaneLayout.NONE, split.layout)
        assertEquals("b", split.secondaryTabId)
    }

    @Test
    fun `shortcut fallback creates a session when fewer than two tabs exist`() {
        val split = TerminalSplitState()
        split.cycle(listOf("a"), "a") { "fresh" }
        assertEquals(SplitPaneLayout.HORIZONTAL, split.layout)
        assertEquals("fresh", split.secondaryTabId)
    }

    @Test
    fun `setSecondary replaces the secondary tab`() {
        val split = TerminalSplitState()
        split.setSecondary("z")
        assertEquals("z", split.secondaryTabId)
    }
}

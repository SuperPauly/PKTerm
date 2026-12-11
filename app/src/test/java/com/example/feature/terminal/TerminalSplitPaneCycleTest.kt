package com.example.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalSplitPaneCycleTest {
    private val tabs = listOf("a", "b")

    @Test
    fun `cycles layouts and keeps the chosen secondary tab`() {
        val first = cycleSplitPane(SplitPaneSelection(SplitPaneLayout.NONE, null), tabs, "a")
        assertEquals(SplitPaneSelection(SplitPaneLayout.HORIZONTAL, "b"), first)
        val second = cycleSplitPane(first, tabs, "a")
        assertEquals(SplitPaneSelection(SplitPaneLayout.VERTICAL, "b"), second)
        assertEquals(SplitPaneSelection(SplitPaneLayout.NONE, "b"), cycleSplitPane(second, tabs, "a"))
    }

    @Test
    fun `single tab without fallback leaves secondary empty`() {
        val next = cycleSplitPane(SplitPaneSelection(SplitPaneLayout.NONE, null), listOf("a"), "a")
        assertEquals(SplitPaneLayout.HORIZONTAL, next.layout)
        assertNull(next.secondaryTabId)
    }

    @Test
    fun `shortcut creates a session only when fewer than two tabs exist`() {
        val created = cycleSplitPane(SplitPaneSelection(SplitPaneLayout.NONE, null), listOf("a"), "a") { "new" }
        assertEquals(SplitPaneSelection(SplitPaneLayout.HORIZONTAL, "new"), created)
        val reused = cycleSplitPane(SplitPaneSelection(SplitPaneLayout.NONE, null), tabs, "a") { error("must not create") }
        assertEquals(SplitPaneSelection(SplitPaneLayout.HORIZONTAL, "b"), reused)
    }
}

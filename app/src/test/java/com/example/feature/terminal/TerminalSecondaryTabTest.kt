package com.example.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalSecondaryTabTest {
    private val tabs = listOf("a", "b", "c")

    @Test
    fun `no secondary tab when split is off`() {
        assertNull(resolveSecondaryTabId(SplitPaneLayout.NONE, tabs, "a", "b"))
    }

    @Test
    fun `keeps the chosen secondary tab`() {
        assertEquals("c", resolveSecondaryTabId(SplitPaneLayout.HORIZONTAL, tabs, "a", "c"))
    }

    @Test
    fun `falls back to another tab when the chosen one is active or missing`() {
        assertEquals("b", resolveSecondaryTabId(SplitPaneLayout.VERTICAL, tabs, "a", "a"))
        assertEquals("b", resolveSecondaryTabId(SplitPaneLayout.VERTICAL, tabs, "a", "gone"))
        assertEquals("b", resolveSecondaryTabId(SplitPaneLayout.VERTICAL, tabs, "a", null))
    }

    @Test
    fun `single tab has no secondary`() {
        assertNull(resolveSecondaryTabId(SplitPaneLayout.HORIZONTAL, listOf("a"), "a", null))
    }
}

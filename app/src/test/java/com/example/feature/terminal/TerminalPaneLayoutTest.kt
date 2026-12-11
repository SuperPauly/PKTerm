package com.example.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalPaneLayoutTest {
    @Test
    fun `explicit single and horizontal layouts ignore available space`() {
        assertEquals(SplitPaneLayout.NONE, resolveTerminalPaneLayout(SplitPaneLayout.NONE, 900f, 450f))
        assertEquals(SplitPaneLayout.HORIZONTAL, resolveTerminalPaneLayout(SplitPaneLayout.HORIZONTAL, 400f, 800f))
    }

    @Test
    fun `vertical panes adapt only when wide and short`() {
        assertEquals(SplitPaneLayout.HORIZONTAL, resolveTerminalPaneLayout(SplitPaneLayout.VERTICAL, 840f, 479f))
        assertEquals(SplitPaneLayout.VERTICAL, resolveTerminalPaneLayout(SplitPaneLayout.VERTICAL, 839f, 479f))
        assertEquals(SplitPaneLayout.VERTICAL, resolveTerminalPaneLayout(SplitPaneLayout.VERTICAL, 840f, 480f))
    }
}

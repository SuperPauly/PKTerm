package com.example.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalClipboardTest {
    @Test
    fun `blank text is not copied and explains why`() {
        val plan = terminalCopyPlan("Last Line", "  \n ")
        assertNull(plan.text)
        assertEquals("Nothing to copy (Last Line is empty)", plan.toast)
    }

    @Test
    fun `trailing whitespace is trimmed and a single line is singular`() {
        val plan = terminalCopyPlan("Cursor Line", "ls -la   \n")
        assertEquals("ls -la", plan.text)
        assertEquals("Copied Cursor Line (1 line)", plan.toast)
    }

    @Test
    fun `multiple lines are counted after trimming`() {
        val plan = terminalCopyPlan("Last Output", "a\nb\nc\n\n")
        assertEquals("a\nb\nc", plan.text)
        assertEquals("Copied Last Output (3 lines)", plan.toast)
    }

    @Test
    fun `auto copy toast reports the character count`() {
        assertEquals("Auto-copied selection (5 chars)", terminalAutoCopyToast("hello"))
    }
}

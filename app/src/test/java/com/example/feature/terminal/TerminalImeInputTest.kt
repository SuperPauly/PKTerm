package com.example.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalImeInputTest {
    @Test
    fun `sentinel alone is ignored and deleting it is backspace`() {
        assertNull(decodeTerminalImeInput("\u200B"))
        assertEquals(TerminalImeInput.Backspace, decodeTerminalImeInput(""))
    }

    @Test
    fun `text and newline reach the existing input pipeline`() {
        assertEquals(TerminalImeInput.Text("ls\n"), decodeTerminalImeInput("\u200Bls\n"))
        assertEquals(TerminalImeInput.Text("abc"), decodeTerminalImeInput("a\u200Bbc"))
    }
}

package com.example.feature.terminal

import com.example.ui.components.TerminalPasteHelper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalInputLogicTest {
    @Test
    fun `control code maps letters regardless of case`() {
        assertEquals(1, controlCodeFor('a'))
        assertEquals(3, controlCodeFor('c'))
        assertEquals(3, controlCodeFor('C'))
        assertEquals(26, controlCodeFor('z'))
    }

    @Test
    fun `control code passes other characters through`() {
        assertEquals('['.code, controlCodeFor('['))
    }

    @Test
    fun `empty clipboard pastes nothing`() {
        assertEquals(PasteOutcome.None, resolveClipboardPaste("", bracketed = false))
    }

    @Test
    fun `multiline unbracketed paste needs confirmation`() {
        assertEquals(PasteOutcome.Confirm("a\nb"), resolveClipboardPaste("a\nb", bracketed = false))
    }

    @Test
    fun `multiline bracketed paste is sent directly`() {
        val outcome = resolveClipboardPaste("a\nb", bracketed = true)
        assertTrue(outcome is PasteOutcome.Send)
        assertArrayEquals(
            TerminalPasteHelper.formatPastePayload("a\nb", true),
            (outcome as PasteOutcome.Send).payload,
        )
    }

    @Test
    fun `single line paste is sent directly`() {
        assertTrue(resolveClipboardPaste("ls", bracketed = false) is PasteOutcome.Send)
    }
}

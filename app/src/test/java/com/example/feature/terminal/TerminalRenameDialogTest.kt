package com.example.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalRenameDialogTest {
    @Test
    fun `blank input is ignored`() {
        assertNull(terminalRenamedTitle(""))
        assertNull(terminalRenamedTitle("  \t "))
    }

    @Test
    fun `title is trimmed before saving`() {
        assertEquals("prod db", terminalRenamedTitle("  prod db "))
    }
}

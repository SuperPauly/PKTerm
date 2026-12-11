package com.example.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalConfirmationsTest {
    @Test
    fun `short paste is previewed whole`() {
        assertEquals("a\nb", multilinePastePreview("a\nb"))
        assertEquals("x".repeat(360), multilinePastePreview("x".repeat(360)))
    }

    @Test
    fun `long paste is cut at 360 chars with an ellipsis line`() {
        assertEquals("x".repeat(360) + "\n…", multilinePastePreview("x".repeat(361)))
    }
}

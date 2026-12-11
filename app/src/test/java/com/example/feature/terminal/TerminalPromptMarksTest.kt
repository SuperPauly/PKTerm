package com.example.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalPromptMarksTest {
    @Test
    fun `previous mark is the nearest one above the viewport top`() {
        assertEquals(10L, previousPromptMark(listOf(5L, 10L, 20L), currentTopAbs = 15L))
    }

    @Test
    fun `previous mark falls back to the first block when none is above`() {
        assertEquals(5L, previousPromptMark(listOf(5L, 10L), currentTopAbs = 3L))
    }

    @Test
    fun `previous mark is null without blocks`() {
        assertNull(previousPromptMark(emptyList(), currentTopAbs = 3L))
    }

    @Test
    fun `next mark is the nearest one below the viewport top`() {
        assertEquals(20L, nextPromptMark(listOf(5L, 10L, 20L, 30L), currentTopAbs = 15L))
    }

    @Test
    fun `next mark is null when viewport is past the last mark`() {
        assertNull(nextPromptMark(listOf(5L, 10L), currentTopAbs = 15L))
    }
}

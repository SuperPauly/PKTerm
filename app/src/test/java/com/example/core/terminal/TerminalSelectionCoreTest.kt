package com.example.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalSelectionCoreTest {
    @Test
    fun `wide spacer selects its lead and wrapped lines copy graphemes without a newline`() {
        val fixtureRows = listOf(Row("A世\u0000B", wrapped = true), Row("C   "))
        val grid = object : TerminalSelectionGrid {
            override val rows: Int = 2
            override val cols: Int = 4
            override fun rowAt(row: Int): TerminalSelectionRow = fixtureRows[row]
        }
        val word = TerminalSelectionCore.selectWordAt(grid, screenRow = 0, col = 2)
        assertEquals(TerminalSelectionRange(TerminalCellCoord(0, 1), TerminalCellCoord(0, 2)), word)
        assertEquals("世", TerminalSelectionCore.extractSelectedText(grid, word))
        val line = TerminalSelectionCore.selectLineAt(grid, screenRow = 1)
        assertEquals("A世BC", TerminalSelectionCore.extractSelectedText(grid, line))
    }

    private class Row(private val text: String, override val wrapped: Boolean = false) : TerminalSelectionRow {
        override fun charAt(col: Int): Char = text[col]
        override fun graphemeAt(col: Int): String? = if (isWideLead(col)) "世" else null
        override fun isWideLead(col: Int): Boolean = text[col] == '世'
        override fun isWideSpacer(col: Int): Boolean = text[col] == '\u0000'
    }
}

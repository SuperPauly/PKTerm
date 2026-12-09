package com.example.ui.components

import com.example.core.terminal.TerminalSelectionCore
import com.example.core.terminal.TerminalSelectionGrid
import com.example.core.terminal.TerminalSelectionRange
import com.example.core.terminal.TerminalSelectionRow
import com.example.kitty.PrimitiveTerminalRow
import com.example.kitty.TerminalBuffer

object TerminalSelectionController {
    fun selectWordAt(buffer: TerminalBuffer, screenRow: Int, col: Int): TerminalSelectionRange =
        TerminalSelectionCore.selectWordAt(BufferGrid(buffer), screenRow, col)

    fun selectLineAt(buffer: TerminalBuffer, screenRow: Int): TerminalSelectionRange =
        TerminalSelectionCore.selectLineAt(BufferGrid(buffer), screenRow)

    fun extractSelectedText(buffer: TerminalBuffer, range: TerminalSelectionRange): String =
        TerminalSelectionCore.extractSelectedText(BufferGrid(buffer), range)

    private class BufferGrid(private val buffer: TerminalBuffer) : TerminalSelectionGrid {
        override val rows: Int get() = buffer.rows.coerceAtLeast(1)
        override val cols: Int get() = buffer.cols.coerceAtLeast(1)
        override fun rowAt(row: Int): TerminalSelectionRow = BufferRow(buffer.getVisiblePrimitiveRow(row))
    }

    private class BufferRow(private val row: PrimitiveTerminalRow) : TerminalSelectionRow {
        override val wrapped: Boolean get() = row.wrapped
        override fun charAt(col: Int): Char = row.chars[col]
        override fun graphemeAt(col: Int): String? = row.graphemes[col]
        override fun isWideLead(col: Int): Boolean = (row.styleFlags[col] and TerminalBuffer.STYLE_WIDE_LEAD) != 0
        override fun isWideSpacer(col: Int): Boolean = (row.styleFlags[col] and TerminalBuffer.STYLE_WIDE_SPACER) != 0
    }
}

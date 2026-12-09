package com.example.core.terminal

data class TerminalCellCoord(val row: Int, val col: Int) : Comparable<TerminalCellCoord> {
    override fun compareTo(other: TerminalCellCoord): Int = if (row != other.row) row.compareTo(other.row) else col.compareTo(other.col)
}

data class TerminalSelectionRange(val start: TerminalCellCoord, val end: TerminalCellCoord) {
    val orderedStart: TerminalCellCoord get() = minOf(start, end)
    val orderedEnd: TerminalCellCoord get() = maxOf(start, end)

    fun containsCell(row: Int, col: Int): Boolean = TerminalCellCoord(row, col) in orderedStart..orderedEnd
}

interface TerminalSelectionGrid {
    val rows: Int
    val cols: Int
    fun rowAt(row: Int): TerminalSelectionRow
}

interface TerminalSelectionRow {
    val wrapped: Boolean
    fun charAt(col: Int): Char
    fun graphemeAt(col: Int): String?
    fun isWideLead(col: Int): Boolean
    fun isWideSpacer(col: Int): Boolean
}

object TerminalSelectionCore {
    fun selectWordAt(grid: TerminalSelectionGrid, screenRow: Int, col: Int): TerminalSelectionRange {
        val rowIndex = screenRow.coerceIn(0, grid.rows - 1)
        val row = grid.rowAt(rowIndex)
        val cell = col.coerceIn(0, grid.cols - 1)
        val anchor = if (cell > 0 && row.isWideSpacer(cell)) cell - 1 else cell
        val wide = row.isWideLead(anchor)
        if (row.charAt(anchor).isPadding()) return range(rowIndex, anchor, rowIndex, anchor)
        var start = anchor
        while (start > 0) {
            val previous = start - 1
            val lead = if (previous > 0 && row.isWideSpacer(previous)) previous - 1 else previous
            if (!row.joinsWord(lead, wide)) break
            start = lead
        }
        var end = row.includeSpacer(anchor, wide, grid.cols)
        while (end + 1 < grid.cols && row.joinsWord(end + 1, wide)) end = row.includeSpacer(end + 1, wide, grid.cols)
        return range(rowIndex, start, rowIndex, end)
    }

    fun selectLineAt(grid: TerminalSelectionGrid, screenRow: Int): TerminalSelectionRange {
        var start = screenRow.coerceIn(0, grid.rows - 1)
        var end = start
        while (start > 0 && grid.rowAt(start - 1).wrapped) start--
        while (end + 1 < grid.rows && grid.rowAt(end).wrapped) end++
        val lastRow = grid.rowAt(end)
        var lastCol = grid.cols - 1
        while (lastCol > 0 && lastRow.charAt(lastCol).isPadding() && !lastRow.isWideSpacer(lastCol)) lastCol--
        return range(start, 0, end, lastCol)
    }

    fun extractSelectedText(grid: TerminalSelectionGrid, range: TerminalSelectionRange): String = buildString {
        val start = range.orderedStart
        val end = range.orderedEnd
        val maxCol = grid.cols - 1
        for (index in start.row.coerceIn(0, grid.rows - 1)..end.row.coerceIn(0, grid.rows - 1)) {
            val row = grid.rowAt(index)
            val firstCol = if (index == start.row) start.col.coerceIn(0, maxCol) else 0
            val lastCol = if (index == end.row) end.col.coerceIn(0, maxCol) else maxCol
            val text = buildString {
                for (col in firstCol..lastCol) {
                    if (!row.isWideSpacer(col)) append(row.graphemeAt(col) ?: row.charAt(col).let { if (it == '\u0000') ' ' else it })
                }
            }
            append(if (row.wrapped && index != end.row) text else text.trimEnd(' '))
            if (index < end.row && !row.wrapped) append('\n')
        }
    }

    private fun Char.isPadding(): Boolean = this == '\u0000' || this == ' '

    private fun TerminalSelectionRow.joinsWord(index: Int, wide: Boolean): Boolean {
        val char = charAt(index)
        return if (wide) {
            isWideLead(index) && !char.isPadding()
        } else {
            !isWideLead(index) && (char.isLetterOrDigit() || char in "_-./~:@%+=\$")
        }
    }

    private fun TerminalSelectionRow.includeSpacer(index: Int, wide: Boolean, cols: Int): Int =
        if (wide && index + 1 < cols && isWideSpacer(index + 1)) index + 1 else index

    private fun range(startRow: Int, startCol: Int, endRow: Int, endCol: Int) =
        TerminalSelectionRange(TerminalCellCoord(startRow, startCol), TerminalCellCoord(endRow, endCol))
}

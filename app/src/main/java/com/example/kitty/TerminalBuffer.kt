package com.example.kitty

import androidx.compose.ui.graphics.Color
import com.example.theme.RainglowTheme

data class TerminalCell(
    var char: Char = ' ',
    var fgColor: Color? = null,
    var bgColor: Color? = null,
    var isBold: Boolean = false,
    var isItalic: Boolean = false,
    var isUnderline: Boolean = false,
    var isUndercurl: Boolean = false,
    var isStrikethrough: Boolean = false,
    var isInverse: Boolean = false,
    var isBlink: Boolean = false,
    var kittyImageId: Int? = null
) {
    fun reset() {
        char = ' '
        fgColor = null
        bgColor = null
        isBold = false
        isItalic = false
        isUnderline = false
        isUndercurl = false
        isStrikethrough = false
        isInverse = false
        isBlink = false
        kittyImageId = null
    }

    fun copyFrom(other: TerminalCell) {
        char = other.char
        fgColor = other.fgColor
        bgColor = other.bgColor
        isBold = other.isBold
        isItalic = other.isItalic
        isUnderline = other.isUnderline
        isUndercurl = other.isUndercurl
        isStrikethrough = other.isStrikethrough
        isInverse = other.isInverse
        isBlink = other.isBlink
        kittyImageId = other.kittyImageId
    }
}

enum class CursorStyle {
    BLOCK,
    UNDERLINE,
    BAR
}

class TerminalBuffer(
    var cols: Int = 80,
    var rows: Int = 24,
    val maxScrollback: Int = 3000
) {
    // Current primary and alternate screen grids
    private var primaryScreen: Array<Array<TerminalCell>> = createScreen(cols, rows)
    private var alternateScreen: Array<Array<TerminalCell>> = createScreen(cols, rows)
    private val scrollbackBuffer = ArrayList<Array<TerminalCell>>()

    var isAlternateBuffer: Boolean = false
        private set

    // Cursor position (0-indexed)
    var cursorCol: Int = 0
    var cursorRow: Int = 0
    var isCursorVisible: Boolean = true
    var cursorStyle: CursorStyle = CursorStyle.BLOCK

    // Saved cursor for ESC 7 / 8 and CSI s / u
    private var savedCursorCol: Int = 0
    private var savedCursorRow: Int = 0

    // View scroll offset in scrollback buffer (0 = bottom / live view)
    var scrollOffset: Int = 0

    // Dirty row tracking for hardware accelerated rendering
    var dirtyRows = BooleanArray(rows) { true }
    var bufferVersion: Long = 0L

    val keyboardState = KittyProtocol.KeyboardState()

    private fun createScreen(cols: Int, rows: Int): Array<Array<TerminalCell>> {
        return Array(rows) {
            Array(cols) { TerminalCell() }
        }
    }

    private fun activeScreen(): Array<Array<TerminalCell>> {
        return if (isAlternateBuffer) alternateScreen else primaryScreen
    }

    @Synchronized
    fun markDirty(row: Int) {
        val current = dirtyRows
        if (row in current.indices) {
            current[row] = true
            bufferVersion++
        }
    }

    @Synchronized
    fun markAllDirty() {
        val current = dirtyRows
        for (i in current.indices) {
            current[i] = true
        }
        bufferVersion++
    }

    @Synchronized
    fun resize(newCols: Int, newRows: Int) {
        if (newCols <= 0 || newRows <= 0) return
        if (newCols == cols && newRows == rows) return

        val newPrimary = Array(newRows) { r ->
            Array(newCols) { c ->
                if (r < rows && c < cols) primaryScreen[r][c] else TerminalCell()
            }
        }
        val newAlternate = Array(newRows) { r ->
            Array(newCols) { c ->
                if (r < rows && c < cols) alternateScreen[r][c] else TerminalCell()
            }
        }

        primaryScreen = newPrimary
        alternateScreen = newAlternate
        cols = newCols
        rows = newRows
        dirtyRows = BooleanArray(newRows) { true }

        cursorCol = cursorCol.coerceIn(0, (cols - 1).coerceAtLeast(0))
        cursorRow = cursorRow.coerceIn(0, (rows - 1).coerceAtLeast(0))
        markAllDirty()
    }

    @Synchronized
    fun setAlternateBuffer(enabled: Boolean) {
        if (isAlternateBuffer != enabled) {
            isAlternateBuffer = enabled
            markAllDirty()
        }
    }

    fun writeChar(
        c: Char,
        fg: Color?,
        bg: Color?,
        bold: Boolean,
        italic: Boolean,
        underline: Boolean,
        undercurl: Boolean,
        strikethrough: Boolean,
        inverse: Boolean,
        blink: Boolean
    ) {
        when (c) {
            '\r' -> {
                cursorCol = 0
                return
            }
            '\n' -> {
                newLine()
                return
            }
            '\b' -> {
                if (cursorCol > 0) cursorCol--
                return
            }
            '\t' -> {
                val nextTab = (cursorCol / 8 + 1) * 8
                cursorCol = nextTab.coerceAtMost(cols - 1)
                return
            }
            '\u0007' -> { // Bell
                return
            }
        }

        if (cursorCol >= cols) {
            newLine()
        }

        val screen = activeScreen()
        if (cursorRow in 0 until rows && cursorCol in 0 until cols) {
            val cell = screen[cursorRow][cursorCol]
            cell.char = c
            cell.fgColor = fg
            cell.bgColor = bg
            cell.isBold = bold
            cell.isItalic = italic
            cell.isUnderline = underline
            cell.isUndercurl = undercurl
            cell.isStrikethrough = strikethrough
            cell.isInverse = inverse
            cell.isBlink = blink
            cell.kittyImageId = null

            markDirty(cursorRow)
            cursorCol++
        }
    }

    fun newLine() {
        cursorCol = 0
        if (cursorRow < rows - 1) {
            cursorRow++
            markDirty(cursorRow)
        } else {
            scrollUp()
        }
    }

    fun scrollUp() {
        val screen = activeScreen()
        if (!isAlternateBuffer) {
            // Save top row to scrollback
            val savedRow = Array(cols) { c ->
                TerminalCell().apply { copyFrom(screen[0][c]) }
            }
            if (scrollbackBuffer.size >= maxScrollback) {
                scrollbackBuffer.removeAt(0)
            }
            scrollbackBuffer.add(savedRow)
        }

        // Shift rows up
        for (r in 0 until rows - 1) {
            for (c in 0 until cols) {
                screen[r][c].copyFrom(screen[r + 1][c])
            }
        }
        // Clear bottom row
        for (c in 0 until cols) {
            screen[rows - 1][c].reset()
        }
        markAllDirty()
    }

    fun eraseScreen(mode: Int) {
        val screen = activeScreen()
        when (mode) {
            0 -> { // Erase from cursor to end
                for (c in cursorCol until cols) screen[cursorRow][c].reset()
                for (r in cursorRow + 1 until rows) {
                    for (c in 0 until cols) screen[r][c].reset()
                }
            }
            1 -> { // Erase from start to cursor
                for (r in 0 until cursorRow) {
                    for (c in 0 until cols) screen[r][c].reset()
                }
                for (c in 0..cursorCol.coerceAtMost(cols - 1)) screen[cursorRow][c].reset()
            }
            2, 3 -> { // Erase all
                for (r in 0 until rows) {
                    for (c in 0 until cols) screen[r][c].reset()
                }
                if (mode == 3 && !isAlternateBuffer) {
                    scrollbackBuffer.clear()
                }
            }
        }
        markAllDirty()
    }

    fun eraseLine(mode: Int) {
        val screen = activeScreen()
        if (cursorRow !in 0 until rows) return
        when (mode) {
            0 -> for (c in cursorCol until cols) screen[cursorRow][c].reset()
            1 -> for (c in 0..cursorCol.coerceAtMost(cols - 1)) screen[cursorRow][c].reset()
            2 -> for (c in 0 until cols) screen[cursorRow][c].reset()
        }
        markDirty(cursorRow)
    }

    fun saveCursor() {
        savedCursorCol = cursorCol
        savedCursorRow = cursorRow
    }

    fun restoreCursor() {
        cursorCol = savedCursorCol.coerceIn(0, cols - 1)
        cursorRow = savedCursorRow.coerceIn(0, rows - 1)
        markDirty(cursorRow)
    }

    @Synchronized
    fun getVisibleRow(screenRow: Int): Array<TerminalCell> {
        val screen = activeScreen()
        if (screen.isEmpty()) return emptyArray()
        val maxRowIdx = screen.size - 1
        if (scrollOffset == 0 || isAlternateBuffer) {
            return screen[screenRow.coerceIn(0, maxRowIdx)]
        }
        val historyIndex = scrollbackBuffer.size - scrollOffset + screenRow
        return if (historyIndex in 0 until scrollbackBuffer.size) {
            scrollbackBuffer[historyIndex]
        } else {
            val adjustedRow = historyIndex - scrollbackBuffer.size
            if (adjustedRow in 0..maxRowIdx) screen[adjustedRow] else screen[screenRow.coerceIn(0, maxRowIdx)]
        }
    }

    fun getScrollbackLinesCount(): Int = scrollbackBuffer.size

    fun getSelectedText(startCol: Int, startRow: Int, endCol: Int, endRow: Int): String {
        val sb = StringBuilder()
        val r1 = Math.min(startRow, endRow).coerceIn(0, rows - 1)
        val r2 = Math.max(startRow, endRow).coerceIn(0, rows - 1)
        for (r in r1..r2) {
            val line = getVisibleRow(r)
            val c1 = if (r == r1) Math.min(startCol, endCol).coerceIn(0, cols - 1) else 0
            val c2 = if (r == r2) Math.max(startCol, endCol).coerceIn(0, cols - 1) else cols - 1
            for (c in c1..c2) {
                sb.append(line[c].char)
            }
            if (r < r2) sb.append('\n')
        }
        return sb.toString().trimEnd()
    }
}

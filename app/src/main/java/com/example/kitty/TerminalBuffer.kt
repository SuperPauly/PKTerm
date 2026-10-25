package com.example.kitty

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    private val scrollbackBuffer = ArrayList<Array<TerminalCell>>(256)

    var isAlternateBuffer: Boolean = false
        private set

    // Cursor position (0-indexed)
    var cursorCol: Int = 0
    var cursorRow: Int = 0
    var isCursorVisible: Boolean = true
    var cursorStyle: CursorStyle = CursorStyle.BLOCK

    // Scroll region (0-indexed inclusive) for DECSTBM (vim / less / htop / tmux)
    private var scrollTop: Int = 0
    private var scrollBottom: Int = rows - 1

    // Saved cursor for ESC 7 / 8 and CSI s / u
    private var savedCursorCol: Int = 0
    private var savedCursorRow: Int = 0

    // View scroll offset in scrollback buffer (0 = bottom / live view)
    var scrollOffset: Int = 0

    // Dirty row tracking & reactive version counter for hardware-accelerated rendering
    var dirtyRows = BooleanArray(rows) { true }
    @Volatile
    var bufferVersion: Long = 0L

    private val _versionFlow = MutableStateFlow(0L)
    val versionFlow: StateFlow<Long> = _versionFlow.asStateFlow()

    // Tracks last user keystroke timestamp so the cursor stays solid while actively typing
    @Volatile
    var lastInputTimestamp: Long = 0L

    val keyboardState = KittyProtocol.KeyboardState()

    private fun createScreen(cols: Int, rows: Int): Array<Array<TerminalCell>> {
        return Array(rows) {
            Array(cols) { TerminalCell() }
        }
    }

    private fun activeScreen(): Array<Array<TerminalCell>> {
        return if (isAlternateBuffer) alternateScreen else primaryScreen
    }

    fun recordUserInput() {
        lastInputTimestamp = System.currentTimeMillis()
        // If user was scrolled up in history, snap back to live bottom on typing
        if (scrollOffset != 0) {
            scrollOffset = 0
            markAllDirty()
        } else {
            notifyVersionChanged()
        }
    }

    fun notifyVersionChanged() {
        _versionFlow.value = ++bufferVersion
    }

    @Synchronized
    fun markDirty(row: Int) {
        val current = dirtyRows
        if (row in current.indices) {
            current[row] = true
        }
        _versionFlow.value = ++bufferVersion
    }

    @Synchronized
    fun markAllDirty() {
        val current = dirtyRows
        for (i in current.indices) {
            current[i] = true
        }
        _versionFlow.value = ++bufferVersion
    }

    @Synchronized
    fun resize(newCols: Int, newRows: Int): Boolean {
        if (newCols <= 0 || newRows <= 0) return false
        if (newCols == cols && newRows == rows) return false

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
        scrollTop = 0
        scrollBottom = newRows - 1
        dirtyRows = BooleanArray(newRows) { true }

        cursorCol = cursorCol.coerceIn(0, (cols - 1).coerceAtLeast(0))
        cursorRow = cursorRow.coerceIn(0, (rows - 1).coerceAtLeast(0))
        markAllDirty()
        return true
    }

    @Synchronized
    fun setScrollRegion(topOneBased: Int, bottomOneBased: Int) {
        val t = (topOneBased - 1).coerceIn(0, rows - 1)
        val b = (bottomOneBased - 1).coerceIn(0, rows - 1)
        if (t < b) {
            scrollTop = t
            scrollBottom = b
        } else {
            scrollTop = 0
            scrollBottom = rows - 1
        }
        cursorCol = 0
        cursorRow = 0
    }

    @Synchronized
    fun setAlternateBuffer(enabled: Boolean) {
        if (isAlternateBuffer != enabled) {
            isAlternateBuffer = enabled
            scrollTop = 0
            scrollBottom = rows - 1
            if (enabled) {
                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        alternateScreen[r][c].reset()
                    }
                }
            }
            markAllDirty()
        }
    }

    @Synchronized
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
            '\b', '\u007f' -> {
                if (cursorCol > 0) cursorCol--
                return
            }
            '\t' -> {
                val nextTab = (cursorCol / 8 + 1) * 8
                cursorCol = nextTab.coerceAtMost(cols - 1)
                return
            }
            '\u0007' -> {
                return
            }
        }

        if (c < ' ') return

        if (cursorCol >= cols) {
            cursorCol = 0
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

            val currentDirty = dirtyRows
            if (cursorRow in currentDirty.indices) {
                currentDirty[cursorRow] = true
            }
            cursorCol++
            bufferVersion++
        }
    }

    @Synchronized
    fun newLine() {
        // Note: Standard LF (\n) moves down; in PTY ONLCR mode the remote sends \r\n,
        // but we also reset cursorCol = 0 for local safety if raw LF is emitted.
        cursorCol = 0
        val effectiveBottom = scrollBottom.coerceIn(0, rows - 1)
        if (cursorRow == effectiveBottom) {
            scrollUpRegion(scrollTop.coerceIn(0, effectiveBottom), effectiveBottom)
        } else if (cursorRow < rows - 1) {
            cursorRow++
            val currentDirty = dirtyRows
            if (cursorRow in currentDirty.indices) {
                currentDirty[cursorRow] = true
            }
            bufferVersion++
        }
    }

    @Synchronized
    fun reverseIndex() {
        val effectiveTop = scrollTop.coerceIn(0, rows - 1)
        if (cursorRow == effectiveTop) {
            scrollDownRegion(effectiveTop, scrollBottom.coerceIn(effectiveTop, rows - 1))
        } else if (cursorRow > 0) {
            cursorRow--
            markDirty(cursorRow)
        }
    }

    @Synchronized
    fun scrollUp() {
        scrollUpRegion(0, rows - 1)
    }

    /**
     * O(rows) pointer-shifting scroll up instead of O(rows * cols) cell copying.
     */
    @Synchronized
    fun scrollUpRegion(top: Int, bottom: Int) {
        val screen = activeScreen()
        if (top < 0 || bottom >= rows || top >= bottom) return

        val evictedRow = screen[top]

        // Shift row references up in O(bottom - top)
        for (r in top until bottom) {
            screen[r] = screen[r + 1]
        }

        if (!isAlternateBuffer && top == 0) {
            // Save evicted top row directly to scrollback history without copying cells
            val newBottomRow: Array<TerminalCell> = if (scrollbackBuffer.size >= maxScrollback) {
                val recycled = scrollbackBuffer.removeAt(0)
                if (recycled.size == cols) {
                    for (c in 0 until cols) recycled[c].reset()
                    recycled
                } else {
                    Array(cols) { TerminalCell() }
                }
            } else {
                Array(cols) { TerminalCell() }
            }
            scrollbackBuffer.add(evictedRow)
            screen[bottom] = newBottomRow
        } else {
            // Reuse evictedRow directly as the cleared bottom row (zero allocation)
            for (c in 0 until evictedRow.size) {
                evictedRow[c].reset()
            }
            screen[bottom] = evictedRow
        }

        val currentDirty = dirtyRows
        for (r in top..bottom) {
            if (r in currentDirty.indices) currentDirty[r] = true
        }
        bufferVersion++
    }

    @Synchronized
    fun scrollDownRegion(top: Int, bottom: Int) {
        val screen = activeScreen()
        if (top < 0 || bottom >= rows || top >= bottom) return

        val evictedBottom = screen[bottom]
        for (r in bottom downTo top + 1) {
            screen[r] = screen[r - 1]
        }
        for (c in 0 until evictedBottom.size) {
            evictedBottom[c].reset()
        }
        screen[top] = evictedBottom

        val currentDirty = dirtyRows
        for (r in top..bottom) {
            if (r in currentDirty.indices) currentDirty[r] = true
        }
        bufferVersion++
    }

    @Synchronized
    fun eraseScreen(mode: Int) {
        val screen = activeScreen()
        when (mode) {
            0 -> { // Erase from cursor to end
                if (cursorRow in 0 until rows) {
                    for (c in cursorCol.coerceAtLeast(0) until cols) screen[cursorRow][c].reset()
                }
                for (r in (cursorRow + 1).coerceAtLeast(0) until rows) {
                    for (c in 0 until cols) screen[r][c].reset()
                }
            }
            1 -> { // Erase from start to cursor
                for (r in 0 until cursorRow.coerceAtMost(rows)) {
                    for (c in 0 until cols) screen[r][c].reset()
                }
                if (cursorRow in 0 until rows) {
                    for (c in 0..cursorCol.coerceIn(0, cols - 1)) screen[cursorRow][c].reset()
                }
            }
            2, 3 -> { // Erase all
                for (r in 0 until rows) {
                    for (c in 0 until cols) screen[r][c].reset()
                }
                if (mode == 3 && !isAlternateBuffer) {
                    scrollbackBuffer.clear()
                    scrollOffset = 0
                }
            }
        }
        markAllDirty()
    }

    @Synchronized
    fun eraseLine(mode: Int) {
        val screen = activeScreen()
        if (cursorRow !in 0 until rows) return
        when (mode) {
            0 -> for (c in cursorCol.coerceAtLeast(0) until cols) screen[cursorRow][c].reset()
            1 -> for (c in 0..cursorCol.coerceIn(0, cols - 1)) screen[cursorRow][c].reset()
            2 -> for (c in 0 until cols) screen[cursorRow][c].reset()
        }
        val currentDirty = dirtyRows
        if (cursorRow in currentDirty.indices) currentDirty[cursorRow] = true
        bufferVersion++
    }

    @Synchronized
    fun insertBlankChars(count: Int) {
        val screen = activeScreen()
        if (cursorRow !in 0 until rows || cursorCol !in 0 until cols) return
        val n = count.coerceIn(1, cols - cursorCol)
        val row = screen[cursorRow]
        for (c in cols - 1 downTo cursorCol + n) {
            row[c].copyFrom(row[c - n])
        }
        for (c in cursorCol until (cursorCol + n).coerceAtMost(cols)) {
            row[c].reset()
        }
        markDirty(cursorRow)
    }

    @Synchronized
    fun deleteChars(count: Int) {
        val screen = activeScreen()
        if (cursorRow !in 0 until rows || cursorCol !in 0 until cols) return
        val n = count.coerceIn(1, cols - cursorCol)
        val row = screen[cursorRow]
        for (c in cursorCol until cols - n) {
            row[c].copyFrom(row[c + n])
        }
        for (c in cols - n until cols) {
            row[c].reset()
        }
        markDirty(cursorRow)
    }

    @Synchronized
    fun eraseChars(count: Int) {
        val screen = activeScreen()
        if (cursorRow !in 0 until rows || cursorCol !in 0 until cols) return
        val end = (cursorCol + count.coerceAtLeast(1)).coerceAtMost(cols)
        val row = screen[cursorRow]
        for (c in cursorCol until end) {
            row[c].reset()
        }
        markDirty(cursorRow)
    }

    @Synchronized
    fun saveCursor() {
        savedCursorCol = cursorCol
        savedCursorRow = cursorRow
    }

    @Synchronized
    fun restoreCursor() {
        cursorCol = savedCursorCol.coerceIn(0, (cols - 1).coerceAtLeast(0))
        cursorRow = savedCursorRow.coerceIn(0, (rows - 1).coerceAtLeast(0))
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

    @Synchronized
    fun getScrollbackLinesCount(): Int = scrollbackBuffer.size

    @Synchronized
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

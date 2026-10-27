package com.example.kitty

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Compatibility cell view used by external callers and unit tests.
 * Internally, [TerminalBuffer] stores all character and attribute data in flat primitive
 * [CharArray] and [IntArray] buffers inside [PrimitiveTerminalRow] to eliminate per-character object allocations.
 */
data class TerminalCell(
    var char: Char = ' ',
    var fgColor: Color? = null,
    var bgColor: Color? = null,
    var underlineColor: Color? = null,
    var isBold: Boolean = false,
    var isDim: Boolean = false,
    var isItalic: Boolean = false,
    var isUnderline: Boolean = false,
    var isDoubleUnderline: Boolean = false,
    var isUndercurl: Boolean = false,
    var isDottedUnderline: Boolean = false,
    var isDashedUnderline: Boolean = false,
    var isOverline: Boolean = false,
    var isStrikethrough: Boolean = false,
    var isInverse: Boolean = false,
    var isBlink: Boolean = false,
    var isConcealed: Boolean = false,
    var kittyImageId: Int? = null
) {
    fun reset() {
        char = ' '
        fgColor = null
        bgColor = null
        underlineColor = null
        isBold = false
        isDim = false
        isItalic = false
        isUnderline = false
        isDoubleUnderline = false
        isUndercurl = false
        isDottedUnderline = false
        isDashedUnderline = false
        isOverline = false
        isStrikethrough = false
        isInverse = false
        isBlink = false
        isConcealed = false
        kittyImageId = null
    }
}

/**
 * High-performance primitive row backed exclusively by contiguous [CharArray] and [IntArray] buffers.
 * Eliminates object header overhead and GC churn during high-throughput SSH streaming.
 */
class PrimitiveTerminalRow(cols: Int) {
    var capacity: Int = cols.coerceAtLeast(1)
        private set

    var chars: CharArray = CharArray(capacity) { ' ' }
        private set
    var fgArgb: IntArray = IntArray(capacity)
        private set
    var bgArgb: IntArray = IntArray(capacity)
        private set
    var underlineArgb: IntArray = IntArray(capacity)
        private set
    var styleFlags: IntArray = IntArray(capacity)
        private set

    fun clear() {
        chars.fill(' ')
        fgArgb.fill(0)
        bgArgb.fill(0)
        underlineArgb.fill(0)
        styleFlags.fill(0)
    }

    fun clearRange(startCol: Int, endColExclusive: Int) {
        val s = startCol.coerceIn(0, capacity)
        val e = endColExclusive.coerceIn(s, capacity)
        if (s < e) {
            chars.fill(' ', s, e)
            fgArgb.fill(0, s, e)
            bgArgb.fill(0, s, e)
            underlineArgb.fill(0, s, e)
            styleFlags.fill(0, s, e)
        }
    }

    fun ensureCapacity(newCols: Int) {
        if (newCols <= 0 || newCols == capacity) return
        val newChars = CharArray(newCols) { ' ' }
        val newFg = IntArray(newCols)
        val newBg = IntArray(newCols)
        val newUl = IntArray(newCols)
        val newFlags = IntArray(newCols)

        val copyLen = minOf(capacity, newCols)
        System.arraycopy(chars, 0, newChars, 0, copyLen)
        System.arraycopy(fgArgb, 0, newFg, 0, copyLen)
        System.arraycopy(bgArgb, 0, newBg, 0, copyLen)
        System.arraycopy(underlineArgb, 0, newUl, 0, copyLen)
        System.arraycopy(styleFlags, 0, newFlags, 0, copyLen)

        chars = newChars
        fgArgb = newFg
        bgArgb = newBg
        underlineArgb = newUl
        styleFlags = newFlags
        capacity = newCols
    }

    fun copyCell(fromCol: Int, toCol: Int) {
        chars[toCol] = chars[fromCol]
        fgArgb[toCol] = fgArgb[fromCol]
        bgArgb[toCol] = bgArgb[fromCol]
        underlineArgb[toCol] = underlineArgb[fromCol]
        styleFlags[toCol] = styleFlags[fromCol]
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
    companion object {
        const val STYLE_BOLD = 1 shl 0
        const val STYLE_ITALIC = 1 shl 1
        const val STYLE_UNDERLINE = 1 shl 2
        const val STYLE_UNDERCURL = 1 shl 3
        const val STYLE_STRIKETHROUGH = 1 shl 4
        const val STYLE_INVERSE = 1 shl 5
        const val STYLE_BLINK = 1 shl 6
        const val STYLE_DIM = 1 shl 7
        const val STYLE_HAS_FG = 1 shl 8
        const val STYLE_HAS_BG = 1 shl 9
        const val STYLE_DOUBLE_UNDERLINE = 1 shl 10
        const val STYLE_OVERLINE = 1 shl 11
        const val STYLE_CONCEAL = 1 shl 12
        const val STYLE_HAS_UNDERLINE_COLOR = 1 shl 13
        const val STYLE_DOTTED_UNDERLINE = 1 shl 14
        const val STYLE_DASHED_UNDERLINE = 1 shl 15

        // 60fps frame budget (~16ms per frame)
        const val FRAME_INTERVAL_60FPS_MS = 16L

        fun packStyleFlags(
            bold: Boolean,
            italic: Boolean,
            underline: Boolean,
            undercurl: Boolean,
            strikethrough: Boolean,
            inverse: Boolean,
            blink: Boolean,
            hasFg: Boolean,
            hasBg: Boolean,
            dim: Boolean = false,
            doubleUnderline: Boolean = false,
            dottedUnderline: Boolean = false,
            dashedUnderline: Boolean = false,
            overline: Boolean = false,
            conceal: Boolean = false,
            hasUnderlineColor: Boolean = false
        ): Int {
            var flags = 0
            if (bold) flags = flags or STYLE_BOLD
            if (italic) flags = flags or STYLE_ITALIC
            if (underline) flags = flags or STYLE_UNDERLINE
            if (undercurl) flags = flags or STYLE_UNDERCURL
            if (strikethrough) flags = flags or STYLE_STRIKETHROUGH
            if (inverse) flags = flags or STYLE_INVERSE
            if (blink) flags = flags or STYLE_BLINK
            if (dim) flags = flags or STYLE_DIM
            if (hasFg) flags = flags or STYLE_HAS_FG
            if (hasBg) flags = flags or STYLE_HAS_BG
            if (doubleUnderline) flags = flags or STYLE_DOUBLE_UNDERLINE
            if (dottedUnderline) flags = flags or STYLE_DOTTED_UNDERLINE
            if (dashedUnderline) flags = flags or STYLE_DASHED_UNDERLINE
            if (overline) flags = flags or STYLE_OVERLINE
            if (conceal) flags = flags or STYLE_CONCEAL
            if (hasUnderlineColor) flags = flags or STYLE_HAS_UNDERLINE_COLOR
            return flags
        }

        /**
         * Translates ASCII `0x60..0x7E` in VT100 DEC Special Graphics (`ESC ( 0`) mode
         * into Unicode box-drawing and symbol glyphs.
         */
        fun translateDecSpecialGraphic(c: Char): Char {
            return when (c) {
                '`' -> '\u25C6' // ◆ Diamond
                'a' -> '\u2592' // ▒ Checkerboard
                'b' -> '\u2409' // ␉ HT
                'c' -> '\u240C' // ␌ FF
                'd' -> '\u240D' // ␍ CR
                'e' -> '\u240A' // ␊ LF
                'f' -> '\u00B0' // ° Degree
                'g' -> '\u00B1' // ± Plus/minus
                'h' -> '\u2424' // ␤ NL
                'i' -> '\u240B' // ␋ VT
                'j' -> '\u2518' // ┘ Lower-right corner
                'k' -> '\u2510' // ┐ Upper-right corner
                'l' -> '\u250C' // ┌ Upper-left corner
                'm' -> '\u2514' // └ Lower-left corner
                'n' -> '\u253C' // ┼ Crossing lines
                'o' -> '\u23BA' // ⎺ Scan line 1
                'p' -> '\u23BB' // ⎻ Scan line 3
                'q' -> '\u2500' // ─ Horizontal line
                'r' -> '\u23BC' // ⎼ Scan line 7
                's' -> '\u23BD' // ⎽ Scan line 9
                't' -> '\u251C' // ├ Left tee
                'u' -> '\u2524' // ┤ Right tee
                'v' -> '\u2534' // ┴ Bottom tee
                'w' -> '\u252C' // ┬ Top tee
                'x' -> '\u2502' // │ Vertical line
                'y' -> '\u2264' // ≤ Less than or equal
                'z' -> '\u2265' // ≥ Greater than or equal
                '{' -> '\u03C0' // π Pi
                '|' -> '\u2260' // ≠ Not equal
                '}' -> '\u00A3' // £ UK pound
                '~' -> '\u00B7' // · Centered dot
                else -> c
            }
        }
    }

    // Primary and alternate screen grids backed by primitive CharArray & IntArray rows
    private var primaryScreen: Array<PrimitiveTerminalRow> = createPrimitiveScreen(cols, rows)
    private var alternateScreen: Array<PrimitiveTerminalRow> = createPrimitiveScreen(cols, rows)

    // Circular ring buffer for scrollback history (O(1) wrap-around, zero array shifting)
    private val ringCapacity = maxScrollback.coerceAtLeast(1)
    private val scrollbackRing = arrayOfNulls<PrimitiveTerminalRow>(ringCapacity)
    private var scrollbackHead: Int = 0
    private var scrollbackSize: Int = 0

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

    // G0/G1 Character Set state ('B' = US-ASCII, '0' = DEC Special Graphics) and Shift-Out/Shift-In state
    var g0Charset: Char = 'B'
    var g1Charset: Char = 'B'
    var useG1Charset: Boolean = false

    // Saved cursor & charset state for ESC 7 / 8 and CSI s / u
    private var savedCursorCol: Int = 0
    private var savedCursorRow: Int = 0
    private var savedG0Charset: Char = 'B'
    private var savedG1Charset: Char = 'B'
    private var savedUseG1Charset: Boolean = false

    // View scroll offset in scrollback buffer (0 = bottom / live view)
    var scrollOffset: Int = 0

    // Dirty row tracking & 60fps batched reactive version counter
    var dirtyRows = BooleanArray(rows) { true }
    @Volatile
    var bufferVersion: Long = 0L

    private val _versionFlow = MutableStateFlow(0L)
    val versionFlow: StateFlow<Long> = _versionFlow.asStateFlow()

    // 60fps UI frame batching state to prevent per-character / per-packet UI thread contention
    private val frameBatchScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    @Volatile
    private var lastUiFrameDispatchMs: Long = 0L
    @Volatile
    private var hasPendingUiFrame: Boolean = false
    private var scheduledFrameJob: Job? = null

    // Tracks last user keystroke timestamp so the cursor stays solid while actively typing
    @Volatile
    var lastInputTimestamp: Long = 0L

    val keyboardState = KittyProtocol.KeyboardState()

    // Terminal mode flags for tmux, journalctl, batcat, and less compatibility
    var applicationCursorKeysMode: Boolean
        get() = keyboardState.applicationCursorKeys
        set(value) {
            keyboardState.applicationCursorKeys = value
        }

    var bracketedPasteMode: Boolean = false
    var mouseTrackingMode: Int = 0
    var sgrMouseMode: Boolean = false
    var originMode: Boolean = false
    var autoWrapMode: Boolean = true
    var insertMode: Boolean = false
    var lineFeedNewLineMode: Boolean = false
    var focusReportingMode: Boolean = false
    var alternateScrollMode: Boolean = false
    var synchronizedOutputMode: Boolean = false
    var modifyOtherKeysMode: Int = 0

    // Dynamically tracked cell & viewport pixel dimensions for XTWINOPS (CSI 14/16/18 t) and OSC 1337 ReportCellSize
    @Volatile
    var cellWidthPx: Float = 10.0f
        private set

    @Volatile
    var cellHeightPx: Float = 20.0f
        private set

    @Volatile
    var pixelWidth: Int = 0
        private set

    @Volatile
    var pixelHeight: Int = 0
        private set

    val effectivePixelWidth: Int
        get() = if (pixelWidth > 0) pixelWidth else (cols * cellWidthPx).toInt().coerceAtLeast(1)

    val effectivePixelHeight: Int
        get() = if (pixelHeight > 0) pixelHeight else (rows * cellHeightPx).toInt().coerceAtLeast(1)

    fun updateCellMetrics(
        cellWidthPx: Float,
        cellHeightPx: Float,
        pixelWidth: Int = this.pixelWidth,
        pixelHeight: Int = this.pixelHeight
    ) {
        if (cellWidthPx > 0f) this.cellWidthPx = cellWidthPx
        if (cellHeightPx > 0f) this.cellHeightPx = cellHeightPx
        if (pixelWidth > 0) this.pixelWidth = pixelWidth
        if (pixelHeight > 0) this.pixelHeight = pixelHeight
    }

    /**
     * Soft Terminal Reset (`DECSTR` - `CSI ! p`).
     * Resets terminal modes, scroll margins, and cursor state without clearing the screen grid
     * or dropping active OSC 7501 tasks.
     */
    @Synchronized
    fun softReset() {
        isCursorVisible = true
        cursorStyle = CursorStyle.BLOCK
        originMode = false
        autoWrapMode = true
        insertMode = false
        applicationCursorKeysMode = false
        modifyOtherKeysMode = 0
        scrollTop = 0
        scrollBottom = (rows - 1).coerceAtLeast(0)
        cursorCol = 0
        cursorRow = 0
        savedCursorCol = 0
        savedCursorRow = 0
        g0Charset = 'B'
        g1Charset = 'B'
        useG1Charset = false
        savedG0Charset = 'B'
        savedG1Charset = 'B'
        savedUseG1Charset = false
        markAllDirty()
    }

    // Rich OSC protocol state (OSC 7501, 3008, 21337, 1337, 133, 99, 88, 52, 9;4)
    val oscState = TerminalOscState()

    private fun createPrimitiveScreen(cols: Int, rows: Int): Array<PrimitiveTerminalRow> {
        return Array(rows) { PrimitiveTerminalRow(cols) }
    }

    private fun activeScreen(): Array<PrimitiveTerminalRow> {
        return if (isAlternateBuffer) alternateScreen else primaryScreen
    }

    fun recordUserInput() {
        lastInputTimestamp = System.currentTimeMillis()
        if (scrollOffset != 0) {
            scrollOffset = 0
            markAllDirty()
        } else {
            notifyVersionChanged()
        }
    }

    /**
     * Triggers a 60fps-batched UI frame update.
     * - If >= 16ms has elapsed since the last UI frame, dispatches immediately on the current frame.
     * - If called repeatedly within a 16ms burst (e.g., heavy `htop` or log output), coalesces
     *   updates into the next 16ms (60fps) frame tick.
     */
    fun notifyVersionChanged() {
        val v = ++bufferVersion
        val now = System.currentTimeMillis()
        val elapsed = now - lastUiFrameDispatchMs
        if (elapsed >= FRAME_INTERVAL_60FPS_MS) {
            lastUiFrameDispatchMs = now
            hasPendingUiFrame = false
            scheduledFrameJob?.cancel()
            scheduledFrameJob = null
            _versionFlow.value = v
        } else {
            hasPendingUiFrame = true
            scheduleNext60FpsTick(FRAME_INTERVAL_60FPS_MS - elapsed)
        }
    }

    private fun scheduleNext60FpsTick(delayMs: Long) {
        if (scheduledFrameJob?.isActive == true) return
        scheduledFrameJob = frameBatchScope.launch {
            delay(delayMs.coerceIn(1L, FRAME_INTERVAL_60FPS_MS))
            if (hasPendingUiFrame) {
                hasPendingUiFrame = false
                lastUiFrameDispatchMs = System.currentTimeMillis()
                _versionFlow.value = bufferVersion
            }
        }
    }

    /**
     * Forces an immediate flush of the latest [bufferVersion] to [versionFlow].
     */
    fun flushFrameImmediately() {
        scheduledFrameJob?.cancel()
        scheduledFrameJob = null
        hasPendingUiFrame = false
        lastUiFrameDispatchMs = System.currentTimeMillis()
        _versionFlow.value = bufferVersion
    }

    fun close() {
        scheduledFrameJob?.cancel()
        frameBatchScope.cancel()
    }

    @Synchronized
    fun markDirty(row: Int) {
        val current = dirtyRows
        if (row in current.indices) {
            current[row] = true
        }
        notifyVersionChanged()
    }

    @Synchronized
    fun markAllDirty() {
        val current = dirtyRows
        for (i in current.indices) {
            current[i] = true
        }
        notifyVersionChanged()
    }

    @Synchronized
    fun resize(newCols: Int, newRows: Int): Boolean {
        if (newCols <= 0 || newRows <= 0) return false
        if (newCols == cols && newRows == rows) return false

        val newPrimary = Array(newRows) { r ->
            if (r < rows) {
                primaryScreen[r].apply { ensureCapacity(newCols) }
            } else {
                PrimitiveTerminalRow(newCols)
            }
        }
        val newAlternate = Array(newRows) { r ->
            if (r < rows) {
                alternateScreen[r].apply { ensureCapacity(newCols) }
            } else {
                PrimitiveTerminalRow(newCols)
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
                    alternateScreen[r].clear()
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
        val hasFg = fg != null
        val hasBg = bg != null
        val fgInt = if (hasFg) fg!!.toArgb() else 0
        val bgInt = if (hasBg) bg!!.toArgb() else 0
        val packedFlags = packStyleFlags(
            bold = bold,
            italic = italic,
            underline = underline,
            undercurl = undercurl,
            strikethrough = strikethrough,
            inverse = inverse,
            blink = blink,
            hasFg = hasFg,
            hasBg = hasBg
        )
        writeCharPrimitive(c, fgInt, bgInt, packedFlags)
    }

    /**
     * Zero-allocation primitive character write directly into [CharArray] and [IntArray] row buffers.
     */
    @Synchronized
    fun writeCharPrimitive(
        c: Char,
        fgArgbColor: Int,
        bgArgbColor: Int,
        packedStyleFlags: Int,
        underlineArgbColor: Int = 0
    ) {
        when (c) {
            '\r' -> {
                cursorCol = 0
                return
            }
            '\n', '\u000b', '\u000c' -> {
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
            '\u000e' -> {
                // SO (Shift Out): activate G1 character set
                useG1Charset = true
                return
            }
            '\u000f' -> {
                // SI (Shift In): activate G0 character set
                useG1Charset = false
                return
            }
            '\u0007' -> {
                return
            }
        }

        if (c < ' ') return

        if (cursorCol >= cols) {
            cursorCol = 0
            index()
        }

        val activeCharset = if (useG1Charset) g1Charset else g0Charset
        val mappedChar = if (activeCharset == '0' && c in '\u0060'..'\u007e') {
            translateDecSpecialGraphic(c)
        } else {
            c
        }

        val screen = activeScreen()
        if (cursorRow in 0 until rows && cursorCol in 0 until cols) {
            val row = screen[cursorRow]
            if (cursorCol < row.capacity) {
                row.chars[cursorCol] = mappedChar
                row.fgArgb[cursorCol] = fgArgbColor
                row.bgArgb[cursorCol] = bgArgbColor
                row.underlineArgb[cursorCol] = underlineArgbColor
                row.styleFlags[cursorCol] = packedStyleFlags
            }

            val currentDirty = dirtyRows
            if (cursorRow in currentDirty.indices) {
                currentDirty[cursorRow] = true
            }
            cursorCol++
            bufferVersion++
        }
    }

    /**
     * Line Feed (`LF` / `VT` / `FF`). Preserves [cursorCol] unless [lineFeedNewLineMode] (`LNM`,
     * ANSI mode 20) is explicitly enabled.
     */
    @Synchronized
    fun newLine() {
        if (lineFeedNewLineMode) {
            cursorCol = 0
        }
        index()
    }

    /**
     * Index (`ESC D` / `IND`): moves the cursor down one line in the same column, scrolling
     * `[scrollTop, scrollBottom]` up if at [scrollBottom]. Never modifies [cursorCol].
     */
    @Synchronized
    fun index() {
        val effectiveTop = scrollTop.coerceIn(0, rows - 1)
        val effectiveBottom = scrollBottom.coerceIn(effectiveTop, rows - 1)
        if (cursorRow == effectiveBottom) {
            scrollUpRegion(
                top = effectiveTop,
                bottom = effectiveBottom,
                pushToScrollback = (effectiveTop == 0 && effectiveBottom == rows - 1)
            )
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
        val effectiveBottom = scrollBottom.coerceIn(effectiveTop, rows - 1)
        if (cursorRow == effectiveTop) {
            scrollDownRegion(effectiveTop, effectiveBottom)
        } else if (cursorRow > 0) {
            cursorRow--
            markDirty(cursorRow)
        }
    }

    @Synchronized
    fun scrollUp(count: Int = 1) {
        val effectiveTop = scrollTop.coerceIn(0, rows - 1)
        val effectiveBottom = scrollBottom.coerceIn(effectiveTop, rows - 1)
        val n = count.coerceIn(1, (effectiveBottom - effectiveTop + 1).coerceAtLeast(1))
        val push = (effectiveTop == 0 && effectiveBottom == rows - 1)
        repeat(n) {
            scrollUpRegion(effectiveTop, effectiveBottom, pushToScrollback = push)
        }
    }

    @Synchronized
    fun scrollDown(count: Int = 1) {
        val effectiveTop = scrollTop.coerceIn(0, rows - 1)
        val effectiveBottom = scrollBottom.coerceIn(effectiveTop, rows - 1)
        val n = count.coerceIn(1, (effectiveBottom - effectiveTop + 1).coerceAtLeast(1))
        repeat(n) {
            scrollDownRegion(effectiveTop, effectiveBottom)
        }
    }

    /**
     * Insert [count] blank lines at [cursorRow] (`CSI Ps L` / `IL`), shifting lines in
     * `[cursorRow, scrollBottom]` down. Ignored if [cursorRow] is outside `[scrollTop, scrollBottom]`.
     */
    @Synchronized
    fun insertLines(count: Int = 1) {
        val effectiveTop = scrollTop.coerceIn(0, rows - 1)
        val effectiveBottom = scrollBottom.coerceIn(effectiveTop, rows - 1)
        if (cursorRow !in effectiveTop..effectiveBottom) return
        val n = count.coerceIn(1, effectiveBottom - cursorRow + 1)
        repeat(n) {
            scrollDownRegion(cursorRow, effectiveBottom)
        }
    }

    /**
     * Delete [count] lines at [cursorRow] (`CSI Ps M` / `DL`), shifting lines in
     * `[cursorRow, scrollBottom]` up. Ignored if [cursorRow] is outside `[scrollTop, scrollBottom]`.
     */
    @Synchronized
    fun deleteLines(count: Int = 1) {
        val effectiveTop = scrollTop.coerceIn(0, rows - 1)
        val effectiveBottom = scrollBottom.coerceIn(effectiveTop, rows - 1)
        if (cursorRow !in effectiveTop..effectiveBottom) return
        val n = count.coerceIn(1, effectiveBottom - cursorRow + 1)
        repeat(n) {
            scrollUpRegion(cursorRow, effectiveBottom, pushToScrollback = false)
        }
    }

    /**
     * O(rows) pointer-shifting scroll up backed by a true O(1) circular scrollback ring buffer
     * of pre-allocated primitive [CharArray]/[IntArray] rows.
     */
    @Synchronized
    fun scrollUpRegion(
        top: Int,
        bottom: Int,
        pushToScrollback: Boolean = (top == 0 && bottom == rows - 1)
    ) {
        val screen = activeScreen()
        if (top < 0 || bottom >= rows || top > bottom) return
        if (top == bottom) {
            screen[top].clear()
            markDirty(top)
            return
        }

        val evictedRow = screen[top]

        // Shift row references up in O(bottom - top)
        for (r in top until bottom) {
            screen[r] = screen[r + 1]
        }

        if (pushToScrollback && !isAlternateBuffer && top == 0 && maxScrollback > 0) {
            if (scrollbackSize < ringCapacity) {
                val tailIdx = (scrollbackHead + scrollbackSize) % ringCapacity
                val recycled = scrollbackRing[tailIdx]
                scrollbackRing[tailIdx] = evictedRow
                scrollbackSize++
                screen[bottom] = if (recycled != null) {
                    recycled.ensureCapacity(cols)
                    recycled.clear()
                    recycled
                } else {
                    PrimitiveTerminalRow(cols)
                }
            } else {
                // Circular ring is full: swap evictedRow into scrollbackHead and advance head in O(1)
                val oldestRow = scrollbackRing[scrollbackHead]
                scrollbackRing[scrollbackHead] = evictedRow
                scrollbackHead = (scrollbackHead + 1) % ringCapacity

                screen[bottom] = if (oldestRow != null) {
                    oldestRow.ensureCapacity(cols)
                    oldestRow.clear()
                    oldestRow
                } else {
                    PrimitiveTerminalRow(cols)
                }
            }
        } else {
            // Reuse evictedRow directly as the cleared bottom row (zero allocation)
            evictedRow.clear()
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
        if (top < 0 || bottom >= rows || top > bottom) return
        if (top == bottom) {
            screen[top].clear()
            markDirty(top)
            return
        }

        val evictedBottom = screen[bottom]
        for (r in bottom downTo top + 1) {
            screen[r] = screen[r - 1]
        }
        evictedBottom.clear()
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
                    screen[cursorRow].clearRange(cursorCol.coerceAtLeast(0), cols)
                }
                for (r in (cursorRow + 1).coerceAtLeast(0) until rows) {
                    screen[r].clear()
                }
            }
            1 -> { // Erase from start to cursor
                for (r in 0 until cursorRow.coerceAtMost(rows)) {
                    screen[r].clear()
                }
                if (cursorRow in 0 until rows) {
                    screen[cursorRow].clearRange(0, (cursorCol + 1).coerceIn(0, cols))
                }
            }
            2, 3 -> { // Erase all
                for (r in 0 until rows) {
                    screen[r].clear()
                }
                if (mode == 3 && !isAlternateBuffer) {
                    scrollbackHead = 0
                    scrollbackSize = 0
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
        val row = screen[cursorRow]
        when (mode) {
            0 -> row.clearRange(cursorCol.coerceAtLeast(0), cols)
            1 -> row.clearRange(0, (cursorCol + 1).coerceIn(0, cols))
            2 -> row.clear()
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
            row.copyCell(c - n, c)
        }
        row.clearRange(cursorCol, (cursorCol + n).coerceAtMost(cols))
        markDirty(cursorRow)
    }

    @Synchronized
    fun deleteChars(count: Int) {
        val screen = activeScreen()
        if (cursorRow !in 0 until rows || cursorCol !in 0 until cols) return
        val n = count.coerceIn(1, cols - cursorCol)
        val row = screen[cursorRow]
        for (c in cursorCol until cols - n) {
            row.copyCell(c + n, c)
        }
        row.clearRange(cols - n, cols)
        markDirty(cursorRow)
    }

    @Synchronized
    fun eraseChars(count: Int) {
        val screen = activeScreen()
        if (cursorRow !in 0 until rows || cursorCol !in 0 until cols) return
        val end = (cursorCol + count.coerceAtLeast(1)).coerceAtMost(cols)
        screen[cursorRow].clearRange(cursorCol, end)
        markDirty(cursorRow)
    }

    @Synchronized
    fun saveCursor() {
        savedCursorCol = cursorCol
        savedCursorRow = cursorRow
        savedG0Charset = g0Charset
        savedG1Charset = g1Charset
        savedUseG1Charset = useG1Charset
    }

    @Synchronized
    fun restoreCursor() {
        cursorCol = savedCursorCol.coerceIn(0, (cols - 1).coerceAtLeast(0))
        cursorRow = savedCursorRow.coerceIn(0, (rows - 1).coerceAtLeast(0))
        g0Charset = savedG0Charset
        g1Charset = savedG1Charset
        useG1Charset = savedUseG1Charset
        markDirty(cursorRow)
    }

    private fun getScrollbackRowAt(logicalIndex: Int): PrimitiveTerminalRow? {
        if (logicalIndex !in 0 until scrollbackSize) return null
        val physicalIndex = (scrollbackHead + logicalIndex) % ringCapacity
        return scrollbackRing[physicalIndex]
    }

    /**
     * Fast direct accessor for the primitive [PrimitiveTerminalRow] at [screenRow]
     * used by [com.example.ui.components.KittyHardwareCanvas] for zero-allocation 60fps rendering.
     */
    @Synchronized
    fun getVisiblePrimitiveRow(screenRow: Int): PrimitiveTerminalRow {
        val screen = activeScreen()
        val maxRowIdx = (screen.size - 1).coerceAtLeast(0)
        if (scrollOffset == 0 || isAlternateBuffer) {
            return screen[screenRow.coerceIn(0, maxRowIdx)]
        }
        val historyIndex = scrollbackSize - scrollOffset + screenRow
        return if (historyIndex in 0 until scrollbackSize) {
            getScrollbackRowAt(historyIndex) ?: screen[screenRow.coerceIn(0, maxRowIdx)]
        } else {
            val adjustedRow = historyIndex - scrollbackSize
            if (adjustedRow in 0..maxRowIdx) screen[adjustedRow] else screen[screenRow.coerceIn(0, maxRowIdx)]
        }
    }

    private fun buildCellFromPrimitive(prim: PrimitiveTerminalRow, col: Int): TerminalCell {
        val flags = prim.styleFlags[col]
        return TerminalCell(
            char = prim.chars[col],
            fgColor = if ((flags and STYLE_HAS_FG) != 0) Color(prim.fgArgb[col]) else null,
            bgColor = if ((flags and STYLE_HAS_BG) != 0) Color(prim.bgArgb[col]) else null,
            underlineColor = if ((flags and STYLE_HAS_UNDERLINE_COLOR) != 0) Color(prim.underlineArgb[col]) else null,
            isBold = (flags and STYLE_BOLD) != 0,
            isDim = (flags and STYLE_DIM) != 0,
            isItalic = (flags and STYLE_ITALIC) != 0,
            isUnderline = (flags and STYLE_UNDERLINE) != 0,
            isDoubleUnderline = (flags and STYLE_DOUBLE_UNDERLINE) != 0,
            isUndercurl = (flags and STYLE_UNDERCURL) != 0,
            isDottedUnderline = (flags and STYLE_DOTTED_UNDERLINE) != 0,
            isDashedUnderline = (flags and STYLE_DASHED_UNDERLINE) != 0,
            isOverline = (flags and STYLE_OVERLINE) != 0,
            isStrikethrough = (flags and STYLE_STRIKETHROUGH) != 0,
            isInverse = (flags and STYLE_INVERSE) != 0,
            isBlink = (flags and STYLE_BLINK) != 0,
            isConcealed = (flags and STYLE_CONCEAL) != 0
        )
    }

    @Synchronized
    fun getCell(row: Int, col: Int): TerminalCell {
        val prim = getVisiblePrimitiveRow(row)
        val safeCol = col.coerceIn(0, (prim.capacity - 1).coerceAtLeast(0))
        return buildCellFromPrimitive(prim, safeCol)
    }

    /**
     * Returns a [TerminalCell] array representation of [screenRow] for compatibility with external callers and tests.
     */
    @Synchronized
    fun getVisibleRow(screenRow: Int): Array<TerminalCell> {
        val prim = getVisiblePrimitiveRow(screenRow)
        val count = minOf(cols, prim.capacity)
        return Array(count) { c -> buildCellFromPrimitive(prim, c) }
    }

    @Synchronized
    fun getScrollbackLinesCount(): Int = scrollbackSize

    @Synchronized
    fun currentAbsoluteRow(): Int = scrollbackSize + cursorRow

    @Synchronized
    fun clearScrollback() {
        scrollbackHead = 0
        scrollbackSize = 0
        scrollOffset = 0
        oscState.clearMarks()
        markAllDirty()
    }

    @Synchronized
    fun scrollToAbsoluteRow(absRow: Int) {
        if (isAlternateBuffer) return
        val totalRows = scrollbackSize + rows
        val clamped = absRow.coerceIn(0, (totalRows - 1).coerceAtLeast(0))
        val desiredOffset = (scrollbackSize - clamped).coerceIn(0, scrollbackSize)
        scrollOffset = desiredOffset
        markAllDirty()
    }

    @Synchronized
    fun getSelectedText(startCol: Int, startRow: Int, endCol: Int, endRow: Int): String {
        val sb = StringBuilder()
        val r1 = minOf(startRow, endRow).coerceIn(0, rows - 1)
        val r2 = maxOf(startRow, endRow).coerceIn(0, rows - 1)
        for (r in r1..r2) {
            val row = getVisiblePrimitiveRow(r)
            val maxCol = (minOf(cols, row.capacity) - 1).coerceAtLeast(0)
            val c1 = if (r == r1) minOf(startCol, endCol).coerceIn(0, maxCol) else 0
            val c2 = if (r == r2) maxOf(startCol, endCol).coerceIn(0, maxCol) else maxCol
            for (c in c1..c2) {
                sb.append(row.chars[c])
            }
            if (r < r2) sb.append('\n')
        }
        return sb.toString().trimEnd()
    }
}

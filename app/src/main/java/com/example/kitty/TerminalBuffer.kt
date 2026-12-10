package com.example.kitty

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.core.terminal.KittyGraphicsStore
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
    var grapheme: String = char.toString(),
    var width: Int = 1,
    var isWideSpacer: Boolean = false,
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
    var kittyImageId: Int? = null,
    var hyperlinkId: Int = 0,
    var hyperlinkUri: String? = null
) {
    fun reset() {
        char = ' '
        grapheme = " "
        width = 1
        isWideSpacer = false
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
        strikethroughReset()
    }

    private fun strikethroughReset() {
        isStrikethrough = false
        isInverse = false
        isBlink = false
        isConcealed = false
        kittyImageId = null
        hyperlinkId = 0
        hyperlinkUri = null
    }
}

/**
 * Interned OSC 8 hyperlink entry stored in [TerminalBuffer]'s link table.
 */
data class HyperlinkEntry(
    val id: Int,
    val uri: String,
    val paramId: String? = null
)

/**
 * Resolved OSC 8 hyperlink at a tapped cell, including both the visible display text
 * across cells sharing [hyperlinkId] and the validated target [uri].
 */
data class ResolvedHyperlink(
    val hyperlinkId: Int,
    val uri: String,
    val displayText: String,
    val paramId: String? = null
)

/**
 * High-performance primitive row backed exclusively by contiguous [CharArray] and [IntArray] buffers,
 * plus a sparse [graphemes] array allocated only on cells containing multi-Char grapheme clusters
 * (combining marks, ZWJ sequences, or supplementary plane emojis).
 */
class PrimitiveTerminalRow(cols: Int) {
    var capacity: Int = cols.coerceAtLeast(1)
        private set

    var chars: CharArray = CharArray(capacity) { ' ' }
        private set
    var graphemes: Array<String?> = arrayOfNulls(capacity)
        private set
    var fgArgb: IntArray = IntArray(capacity)
        private set
    var bgArgb: IntArray = IntArray(capacity)
        private set
    var underlineArgb: IntArray = IntArray(capacity)
        private set
    var styleFlags: IntArray = IntArray(capacity)
        private set
    var hyperlinkIds: IntArray = IntArray(capacity)
        private set
    var wrapped: Boolean = false

    fun clear() {
        chars.fill(' ')
        graphemes.fill(null)
        fgArgb.fill(0)
        bgArgb.fill(0)
        underlineArgb.fill(0)
        styleFlags.fill(0)
        hyperlinkIds.fill(0)
        wrapped = false
    }

    fun clearCell(col: Int) {
        if (col in 0 until capacity) {
            chars[col] = ' '
            graphemes[col] = null
            fgArgb[col] = 0
            bgArgb[col] = 0
            underlineArgb[col] = 0
            styleFlags[col] = 0
            hyperlinkIds[col] = 0
        }
    }

    fun clearRange(startCol: Int, endColExclusive: Int) {
        val s = startCol.coerceIn(0, capacity)
        val e = endColExclusive.coerceIn(s, capacity)
        if (s < e) {
            // Clean up any wide character split at the boundaries of [s, e)
            if (s in 1 until capacity && (styleFlags[s] and TerminalBuffer.STYLE_WIDE_SPACER) != 0) {
                clearCell(s - 1)
            }
            if (e in 1..capacity && (styleFlags[e - 1] and TerminalBuffer.STYLE_WIDE_LEAD) != 0 && e < capacity) {
                clearCell(e)
            }
            chars.fill(' ', s, e)
            graphemes.fill(null, s, e)
            fgArgb.fill(0, s, e)
            bgArgb.fill(0, s, e)
            underlineArgb.fill(0, s, e)
            styleFlags.fill(0, s, e)
            hyperlinkIds.fill(0, s, e)
            if (e >= capacity) {
                wrapped = false
            }
        }
    }

    fun ensureCapacity(newCols: Int) {
        if (newCols <= 0 || newCols == capacity) return
        val newChars = CharArray(newCols) { ' ' }
        val newGraphemes = arrayOfNulls<String>(newCols)
        val newFg = IntArray(newCols)
        val newBg = IntArray(newCols)
        val newUl = IntArray(newCols)
        val newFlags = IntArray(newCols)
        val newLinks = IntArray(newCols)

        val copyLen = minOf(capacity, newCols)
        System.arraycopy(chars, 0, newChars, 0, copyLen)
        System.arraycopy(graphemes, 0, newGraphemes, 0, copyLen)
        System.arraycopy(fgArgb, 0, newFg, 0, copyLen)
        System.arraycopy(bgArgb, 0, newBg, 0, copyLen)
        System.arraycopy(underlineArgb, 0, newUl, 0, copyLen)
        System.arraycopy(styleFlags, 0, newFlags, 0, copyLen)
        System.arraycopy(hyperlinkIds, 0, newLinks, 0, copyLen)

        chars = newChars
        graphemes = newGraphemes
        fgArgb = newFg
        bgArgb = newBg
        underlineArgb = newUl
        styleFlags = newFlags
        hyperlinkIds = newLinks
        capacity = newCols
    }

    fun copyCell(fromCol: Int, toCol: Int) {
        chars[toCol] = chars[fromCol]
        graphemes[toCol] = graphemes[fromCol]
        fgArgb[toCol] = fgArgb[fromCol]
        bgArgb[toCol] = bgArgb[fromCol]
        underlineArgb[toCol] = underlineArgb[fromCol]
        styleFlags[toCol] = styleFlags[fromCol]
        hyperlinkIds[toCol] = hyperlinkIds[fromCol]
    }

    fun copyCellFrom(source: PrimitiveTerminalRow, fromCol: Int, toCol: Int) {
        chars[toCol] = source.chars[fromCol]
        graphemes[toCol] = source.graphemes[fromCol]
        fgArgb[toCol] = source.fgArgb[fromCol]
        bgArgb[toCol] = source.bgArgb[fromCol]
        underlineArgb[toCol] = source.underlineArgb[fromCol]
        styleFlags[toCol] = source.styleFlags[fromCol]
        hyperlinkIds[toCol] = source.hyperlinkIds[fromCol]
    }

    fun lastContentColExclusive(maxCols: Int): Int {
        val limit = minOf(capacity, maxCols)
        for (c in limit - 1 downTo 0) {
            if (chars[c] != ' ' || graphemes[c] != null || styleFlags[c] != 0 || hyperlinkIds[c] != 0) {
                return c + 1
            }
        }
        return 0
    }

    fun wrappedContentLength(maxCols: Int): Int {
        val limit = minOf(capacity, maxCols)
        if (limit <= 0) return 0
        // If a 2-column character wrapped early at `limit - 1`, `limit - 1` was left blank after a wide spacer at `limit - 2`
        if (limit >= 2 &&
            chars[limit - 1] == ' ' &&
            graphemes[limit - 1] == null &&
            styleFlags[limit - 1] == 0 &&
            hyperlinkIds[limit - 1] == 0 &&
            (styleFlags[limit - 2] and TerminalBuffer.STYLE_WIDE_SPACER) != 0
        ) {
            return limit - 1
        }
        return limit
    }

    fun getRowText(colsLimit: Int, trimTrailingWhitespace: Boolean = true): String {
        val limit = minOf(capacity, colsLimit)
        if (limit <= 0) return ""
        val effEnd = if (trimTrailingWhitespace && !wrapped) {
            lastContentColExclusive(limit)
        } else if (wrapped) {
            wrappedContentLength(limit)
        } else {
            limit
        }
        val sb = StringBuilder(effEnd)
        var c = 0
        while (c < effEnd) {
            if ((styleFlags[c] and TerminalBuffer.STYLE_WIDE_SPACER) != 0) {
                c++
                continue
            }
            val gr = graphemes[c]
            if (gr != null) {
                sb.append(gr)
            } else {
                sb.append(chars[c])
            }
            c++
        }
        return if (trimTrailingWhitespace && !wrapped) sb.toString().trimEnd() else sb.toString()
    }
}

data class SavedCursorState(
    val cursorCol: Int = 0,
    val cursorRow: Int = 0,
    val g0Charset: Char = 'B',
    val g1Charset: Char = 'B',
    val useG1Charset: Boolean = false,
    val originMode: Boolean = false,
    val pendingWrap: Boolean = false,
    val fgColor: Color? = null,
    val bgColor: Color? = null,
    val underlineColor: Color? = null,
    val isBold: Boolean = false,
    val isDim: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val isDoubleUnderline: Boolean = false,
    val isUndercurl: Boolean = false,
    val isDottedUnderline: Boolean = false,
    val isDashedUnderline: Boolean = false,
    val isOverline: Boolean = false,
    val isStrikethrough: Boolean = false,
    val isInverse: Boolean = false,
    val isBlink: Boolean = false,
    val isConcealed: Boolean = false
)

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
    internal val kittyGraphics = KittyGraphicsStore<KittyImage> { it.bitmap.allocationByteCount }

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
        const val STYLE_WIDE_LEAD = 1 shl 16
        const val STYLE_WIDE_SPACER = 1 shl 17

        // 60fps frame budget (~16ms per frame)
        const val FRAME_INTERVAL_60FPS_MS = 16L

        // Safety timeout for DECSET 2026 synchronized output buffering
        const val SYNC_OUTPUT_TIMEOUT_MS = 200L

        // Maximum allowed OSC 8 URI length and parameter ID length
        const val MAX_HYPERLINK_URI_LENGTH = 2048
        const val MAX_HYPERLINK_ID_LENGTH = 256
        const val MAX_HYPERLINK_TABLE_ENTRIES = 4096

        /**
         * Validates an OSC 8 URI against the security policy:
         * - Allows ONLY `http://`, `https://`, and `mailto:`.
         * - Explicitly blocks `file`, `intent`, `content`, `javascript`, `data`, `vbscript`, etc.
         * - Rejects URIs exceeding [MAX_HYPERLINK_URI_LENGTH] or containing control characters.
         */
        fun isAllowedHyperlinkUri(uri: String): Boolean {
            if (uri.isEmpty() || uri.length > MAX_HYPERLINK_URI_LENGTH) return false
            if (uri.any { it.code < 0x20 || it.code in 0x7F..0x9F }) return false
            val colonIdx = uri.indexOf(':')
            if (colonIdx <= 0) return false
            val scheme = uri.substring(0, colonIdx).lowercase()
            return when (scheme) {
                "http" -> uri.startsWith("http://", ignoreCase = true) && uri.length > 7
                "https" -> uri.startsWith("https://", ignoreCase = true) && uri.length > 8
                "mailto" -> uri.startsWith("mailto:", ignoreCase = true) && uri.length > 7
                else -> false
            }
        }

        /**
         * Fast Unicode East Asian Width / Emoji `wcwidth` lookup:
         * - `0` for combining marks, zero-width joiners (`U+200D`), variation selectors, and skin-tone modifiers.
         * - `2` for East Asian Wide / Fullwidth CJK ideographs, Hangul, Kana, and presentation emojis.
         * - `1` for standard characters.
         */
        fun wcwidth(codePoint: Int): Int {
            if (codePoint == 0) return 0
            if (codePoint < 0x20 || codePoint in 0x7F..0x9F) return 0

            // Combining marks, zero-width joiners, variation selectors, and emoji skin-tone modifiers
            if (codePoint in 0x0300..0x036F ||
                codePoint in 0x1AB0..0x1AFF ||
                codePoint in 0x1DC0..0x1DFF ||
                codePoint in 0x200B..0x200F ||
                codePoint in 0x202A..0x202E ||
                codePoint in 0x2060..0x2064 ||
                codePoint in 0x20D0..0x20FF ||
                codePoint in 0xFE00..0xFE0F ||
                codePoint in 0xFE20..0xFE2F ||
                codePoint == 0xFEFF ||
                codePoint in 0x1F3FB..0x1F3FF ||
                codePoint in 0xE0100..0xE01EF
            ) {
                return 0
            }

            val charType = Character.getType(codePoint).toByte()
            if (charType == Character.NON_SPACING_MARK ||
                charType == Character.ENCLOSING_MARK ||
                (charType == Character.FORMAT && codePoint != 0x00AD)
            ) {
                return 0
            }

            // Wide CJK, Hangul, Fullwidth, and Emoji blocks
            if (codePoint in 0x1100..0x115F ||
                codePoint in 0x231A..0x231B ||
                codePoint in 0x2329..0x232A ||
                codePoint in 0x23E9..0x23EC ||
                codePoint == 0x23F0 ||
                codePoint == 0x23F3 ||
                codePoint in 0x25FD..0x25FE ||
                codePoint in 0x2614..0x2615 ||
                codePoint in 0x2648..0x2653 ||
                codePoint == 0x267F ||
                codePoint == 0x2693 ||
                codePoint == 0x26A1 ||
                codePoint in 0x26AA..0x26AB ||
                codePoint in 0x26BD..0x26BE ||
                codePoint in 0x26C4..0x26C5 ||
                codePoint == 0x26CE ||
                codePoint == 0x26D4 ||
                codePoint == 0x26EA ||
                codePoint in 0x26F2..0x26F3 ||
                codePoint == 0x26F5 ||
                codePoint == 0x26FA ||
                codePoint == 0x26FD ||
                codePoint == 0x2705 ||
                codePoint in 0x270A..0x270B ||
                codePoint == 0x2728 ||
                codePoint == 0x274C ||
                codePoint == 0x274E ||
                codePoint in 0x2753..0x2755 ||
                codePoint == 0x2757 ||
                codePoint in 0x2795..0x2797 ||
                codePoint == 0x27B0 ||
                codePoint == 0x27BF ||
                codePoint in 0x2B1B..0x2B1C ||
                codePoint == 0x2B50 ||
                codePoint == 0x2B55 ||
                codePoint in 0x2E80..0x303E ||
                codePoint in 0x3041..0x33FF ||
                codePoint in 0x3400..0x4DBF ||
                codePoint in 0x4E00..0x9FFF ||
                codePoint in 0xA000..0xA4CF ||
                codePoint in 0xA960..0xA97F ||
                codePoint in 0xAC00..0xD7A3 ||
                codePoint in 0xF900..0xFAFF ||
                codePoint in 0xFE10..0xFE19 ||
                codePoint in 0xFE30..0xFE6F ||
                codePoint in 0xFF01..0xFF60 ||
                codePoint in 0xFFE0..0xFFE6 ||
                codePoint == 0x1F004 ||
                codePoint == 0x1F0CF ||
                codePoint == 0x1F18E ||
                codePoint in 0x1F191..0x1F19A ||
                codePoint in 0x1F1E6..0x1F251 ||
                codePoint in 0x1F300..0x1F64F ||
                codePoint in 0x1F680..0x1F6FF ||
                codePoint in 0x1F900..0x1F9FF ||
                codePoint in 0x1FA70..0x1FAFF ||
                codePoint in 0x20000..0x3FFFD
            ) {
                return 2
            }

            return 1
        }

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
        fun translateDecSpecialGraphic(c: Char): Char = when (c) {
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

    // Primary and alternate screen grids backed by primitive CharArray & IntArray rows
    private var primaryScreen: Array<PrimitiveTerminalRow> = createPrimitiveScreen(cols, rows)
    private var alternateScreen: Array<PrimitiveTerminalRow> = createPrimitiveScreen(cols, rows)

    // Circular ring buffer for scrollback history (O(1) wrap-around, zero array shifting)
    private val ringCapacity = maxScrollback.coerceAtLeast(1)
    private val scrollbackRing = arrayOfNulls<PrimitiveTerminalRow>(ringCapacity)
    private var scrollbackHead: Int = 0
    private var scrollbackSize: Int = 0

    // Monotonic count of all rows ever scrolled into scrollback on the primary screen
    var totalScrolledRows: Long = 0L
        private set

    var isAlternateBuffer: Boolean = false
        private set

    // Cursor position (0-indexed) & delayed right-margin wrap flag
    var cursorCol: Int = 0
    var cursorRow: Int = 0
    var pendingWrap: Boolean = false
    var isCursorVisible: Boolean = true
    var cursorStyle: CursorStyle = CursorStyle.BLOCK

    // Scroll region (0-indexed inclusive) for DECSTBM (vim / less / htop / tmux)
    var scrollTop: Int = 0
        private set
    var scrollBottom: Int = rows - 1
        private set

    // G0/G1 Character Set state ('B' = US-ASCII, '0' = DEC Special Graphics) and Shift-Out/Shift-In state
    var g0Charset: Char = 'B'
    var g1Charset: Char = 'B'
    var useG1Charset: Boolean = false

    // Last graphic codePoint written (used by REP `CSI Ps b`)
    var lastGraphicCodePoint: Int = 0
        private set

    // Tab stops (default every 8 columns)
    private var tabStops: BooleanArray = BooleanArray(cols.coerceAtLeast(512)) { col -> col > 0 && col % 8 == 0 }

    // Dynamic OSC 4/10/11/12 color overrides (reset by OSC 104/110/111/112, DECSTR, or RIS)
    var dynamicFgOverride: Color? = null
    var dynamicBgOverride: Color? = null
    var dynamicCursorOverride: Color? = null
    val dynamicPaletteOverrides: Array<Color?> = arrayOfNulls(256)

    // OSC 8 Hyperlink interned URI table & per-screen active link state
    private var nextHyperlinkId: Int = 1
    private val internedUris = HashMap<String, String>()
    private val hyperlinkTable = LinkedHashMap<Int, HyperlinkEntry>()
    private val groupedHyperlinkIds = HashMap<String, Int>()
    private var primaryActiveHyperlinkId: Int = 0
    private var alternateActiveHyperlinkId: Int = 0

    val activeHyperlinkId: Int
        get() = if (isAlternateBuffer) alternateActiveHyperlinkId else primaryActiveHyperlinkId

    private fun setActiveHyperlinkIdForCurrentScreen(id: Int) {
        if (isAlternateBuffer) {
            alternateActiveHyperlinkId = id
        } else {
            primaryActiveHyperlinkId = id
        }
    }

    /**
     * Opens or closes an OSC 8 hyperlink (`OSC 8 ; params ; URI ST`).
     * - An empty [rawUri] closes the active link on the current screen.
     * - Allows only `http`, `https`, and `mailto` URIs up to [MAX_HYPERLINK_URI_LENGTH] chars.
     * - Groups segments that specify the same `id=` parameter and URI into the same `hyperlinkId`.
     */
    @Synchronized
    fun setHyperlink(params: String, rawUri: String): Int {
        val cleanedUri = buildString(rawUri.length) {
            for (ch in rawUri) {
                if (ch.code >= 0x20 && ch.code !in 0x7F..0x9F) {
                    append(ch)
                }
            }
        }.trim()

        if (cleanedUri.isEmpty()) {
            setActiveHyperlinkIdForCurrentScreen(0)
            return 0
        }

        if (!isAllowedHyperlinkUri(cleanedUri)) {
            setActiveHyperlinkIdForCurrentScreen(0)
            return 0
        }

        var parsedParamId: String? = null
        if (params.isNotEmpty()) {
            for (token in params.split(':')) {
                val eqIdx = token.indexOf('=')
                if (eqIdx > 0) {
                    val key = token.substring(0, eqIdx).trim()
                    if (key == "id") {
                        val rawVal = token.substring(eqIdx + 1)
                        val cleanId = buildString(rawVal.length) {
                            for (ch in rawVal) {
                                if (ch.code >= 0x20 && ch.code !in 0x7F..0x9F) append(ch)
                            }
                        }.take(MAX_HYPERLINK_ID_LENGTH)
                        if (cleanId.isNotEmpty()) {
                            parsedParamId = cleanId
                        }
                    }
                }
            }
        }

        val internedUri = internedUris.getOrPut(cleanedUri) { cleanedUri }
        if (parsedParamId != null) {
            val groupKey = "${if (isAlternateBuffer) "alt" else "pri"}\u0000$parsedParamId\u0000$internedUri"
            val existingId = groupedHyperlinkIds[groupKey]
            if (existingId != null && hyperlinkTable.containsKey(existingId)) {
                setActiveHyperlinkIdForCurrentScreen(existingId)
                return existingId
            }
            val newId = allocateHyperlinkEntry(internedUri, parsedParamId)
            groupedHyperlinkIds[groupKey] = newId
            setActiveHyperlinkIdForCurrentScreen(newId)
            return newId
        } else {
            val newId = allocateHyperlinkEntry(internedUri, null)
            setActiveHyperlinkIdForCurrentScreen(newId)
            return newId
        }
    }

    private fun allocateHyperlinkEntry(internedUri: String, paramId: String?): Int {
        if (hyperlinkTable.size >= MAX_HYPERLINK_TABLE_ENTRIES) {
            val oldestKey = hyperlinkTable.keys.firstOrNull()
            if (oldestKey != null) {
                hyperlinkTable.remove(oldestKey)
            }
        }
        val id = nextHyperlinkId++
        if (nextHyperlinkId <= 0) nextHyperlinkId = 1
        hyperlinkTable[id] = HyperlinkEntry(id = id, uri = internedUri, paramId = paramId)
        return id
    }

    @Synchronized
    fun clearActiveHyperlink() {
        setActiveHyperlinkIdForCurrentScreen(0)
    }

    @Synchronized
    fun resetHyperlinks() {
        primaryActiveHyperlinkId = 0
        alternateActiveHyperlinkId = 0
        hyperlinkTable.clear()
        internedUris.clear()
        groupedHyperlinkIds.clear()
        nextHyperlinkId = 1
    }

    @Synchronized
    fun getHyperlinkUri(hyperlinkId: Int): String? {
        if (hyperlinkId == 0) return null
        return hyperlinkTable[hyperlinkId]?.uri
    }

    @Synchronized
    fun getHyperlinkEntry(hyperlinkId: Int): HyperlinkEntry? {
        if (hyperlinkId == 0) return null
        return hyperlinkTable[hyperlinkId]
    }

    /**
     * Returns all registered hyperlinks with their display text (if visible on screen) and destination URI.
     */
    @Synchronized
    fun getAllHyperlinks(): List<ResolvedHyperlink> {
        val results = mutableListOf<ResolvedHyperlink>()
        for ((id, entry) in hyperlinkTable) {
            val sb = StringBuilder()
            for (r in 0 until rows) {
                val visRow = getVisiblePrimitiveRow(r)
                val limit = minOf(cols, visRow.capacity)
                for (c in 0 until limit) {
                    if (visRow.hyperlinkIds[c] == id) {
                        if ((visRow.styleFlags[c] and STYLE_WIDE_SPACER) != 0) continue
                        val g = visRow.graphemes[c]
                        if (g != null) sb.append(g) else sb.append(visRow.chars[c])
                    }
                }
            }
            val disp = sb.toString().trim().ifEmpty { entry.uri }
            results.add(ResolvedHyperlink(id, entry.uri, disp, entry.paramId))
        }
        return results
    }

    /**
     * Resolves a tapped hyperlink at `(screenRow, col)`, collecting the visible display text
     * across all visible cells with the same `hyperlinkId`.
     */
    @Synchronized
    fun resolveHyperlinkAt(screenRow: Int, col: Int): ResolvedHyperlink? {
        if (screenRow !in 0 until rows) return null
        val tappedRow = getVisiblePrimitiveRow(screenRow)
        if (col !in 0 until minOf(cols, tappedRow.capacity)) return null
        val linkId = tappedRow.hyperlinkIds[col]
        if (linkId == 0) return null
        val entry = hyperlinkTable[linkId] ?: return null

        val sb = StringBuilder()
        for (r in 0 until rows) {
            val visRow = getVisiblePrimitiveRow(r)
            val limit = minOf(cols, visRow.capacity)
            for (c in 0 until limit) {
                if (visRow.hyperlinkIds[c] == linkId) {
                    if ((visRow.styleFlags[c] and STYLE_WIDE_SPACER) != 0) continue
                    val g = visRow.graphemes[c]
                    if (g != null) {
                        sb.append(g)
                    } else {
                        sb.append(visRow.chars[c])
                    }
                }
            }
        }
        val displayText = sb.toString().trim().ifEmpty { entry.uri }
        return ResolvedHyperlink(
            hyperlinkId = linkId,
            uri = entry.uri,
            displayText = displayText,
            paramId = entry.paramId
        )
    }

    /**
     * Resolves a tapped hyperlink at or within `([rowTolerance], [colTolerance])` of `([screenRow], [col])`
     * so link taps meet Android's 48dp minimum touch target size.
     */
    @Synchronized
    fun resolveHyperlinkNear(
        screenRow: Int,
        col: Int,
        colTolerance: Int = 1,
        rowTolerance: Int = 1
    ): ResolvedHyperlink? {
        resolveHyperlinkAt(screenRow, col)?.let { return it }
        for (dr in -rowTolerance..rowTolerance) {
            for (dc in -colTolerance..colTolerance) {
                if (dr == 0 && dc == 0) continue
                resolveHyperlinkAt(screenRow + dr, col + dc)?.let { return it }
            }
        }
        return null
    }

    // Saved cursor, SGR, charset, DECOM, and pending-wrap state for DECSC/DECRC (ESC 7/8, CSI s/u)
    var savedCursorState: SavedCursorState = SavedCursorState()
        private set

    // View scroll offset in scrollback buffer (0 = bottom / live view)
    var scrollOffset: Int = 0

    // Dirty row tracking & 60fps batched reactive version counter
    var dirtyRows = BooleanArray(rows) { true }

    @Volatile
    var bufferVersion: Long = 0L

    private val _versionFlow = MutableStateFlow(0L)
    val versionFlow: StateFlow<Long> = _versionFlow.asStateFlow()

    // 60fps UI frame batching & DECSET 2026 synchronized output state
    private val frameBatchScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @Volatile
    private var lastUiFrameDispatchMs: Long = 0L

    @Volatile
    private var hasPendingUiFrame: Boolean = false
    private var scheduledFrameJob: Job? = null

    @Volatile
    private var syncOutputStartedAtMs: Long = 0L
    private var syncOutputTimeoutJob: Job? = null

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
        set(value) {
            field = value
            if (!value) {
                pendingWrap = false
            }
        }
    var insertMode: Boolean = false
    var lineFeedNewLineMode: Boolean = false
    var focusReportingMode: Boolean = false
    val focusReportingEnabled: Boolean
        get() = focusReportingMode
    var alternateScrollMode: Boolean = false
    var synchronizedOutputMode: Boolean = false
        set(value) {
            val prev = field
            field = value
            if (value && !prev) {
                syncOutputStartedAtMs = System.currentTimeMillis()
                scheduleSyncOutputSafetyTimeout()
            } else if (!value && prev) {
                syncOutputTimeoutJob?.cancel()
                syncOutputTimeoutJob = null
                flushFrameImmediately()
            }
        }
    var modifyOtherKeysMode: Int = 0

    val effectiveMinRow: Int
        get() = if (originMode) scrollTop.coerceIn(0, (rows - 1).coerceAtLeast(0)) else 0

    val effectiveMaxRow: Int
        get() = if (originMode) {
            scrollBottom.coerceIn(
                effectiveMinRow,
                (rows - 1).coerceAtLeast(0)
            )
        } else {
            (rows - 1).coerceAtLeast(0)
        }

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

    @Synchronized
    @JvmName("applyOriginMode")
    fun setOriginMode(enabled: Boolean) {
        originMode = enabled
        pendingWrap = false
        cursorCol = 0
        cursorRow = if (enabled) scrollTop.coerceIn(0, (rows - 1).coerceAtLeast(0)) else 0
        markDirty(cursorRow)
    }

    @Synchronized
    fun moveCursorTo(rowZeroBased: Int, colZeroBased: Int) {
        pendingWrap = false
        cursorRow = if (originMode) {
            (scrollTop + rowZeroBased).coerceIn(effectiveMinRow, effectiveMaxRow)
        } else {
            rowZeroBased.coerceIn(0, (rows - 1).coerceAtLeast(0))
        }
        cursorCol = colZeroBased.coerceIn(0, (cols - 1).coerceAtLeast(0))
        val dirty = dirtyRows
        if (cursorRow in dirty.indices) dirty[cursorRow] = true
    }

    @Synchronized
    fun moveCursorRowTo(rowZeroBased: Int) {
        pendingWrap = false
        cursorRow = if (originMode) {
            (scrollTop + rowZeroBased).coerceIn(effectiveMinRow, effectiveMaxRow)
        } else {
            rowZeroBased.coerceIn(0, (rows - 1).coerceAtLeast(0))
        }
        val dirty = dirtyRows
        if (cursorRow in dirty.indices) dirty[cursorRow] = true
    }

    @Synchronized
    fun resetTabStops() {
        val cap = maxOf(tabStops.size, cols, 512)
        tabStops = BooleanArray(cap) { col -> col > 0 && col % 8 == 0 }
    }

    private fun ensureTabStopsCapacity(newCols: Int) {
        if (newCols <= tabStops.size) return
        val old = tabStops
        tabStops = BooleanArray(maxOf(newCols, old.size * 2)) { col ->
            if (col < old.size) old[col] else (col > 0 && col % 8 == 0)
        }
    }

    @Synchronized
    fun setTabStopAtCursor() {
        ensureTabStopsCapacity(cols)
        val c = cursorCol.coerceIn(0, (cols - 1).coerceAtLeast(0))
        tabStops[c] = true
    }

    @Synchronized
    fun clearTabStop(mode: Int) {
        ensureTabStopsCapacity(cols)
        when (mode) {
            0 -> {
                if (cursorCol in 0 until tabStops.size) {
                    tabStops[cursorCol] = false
                }
            }
            3 -> {
                tabStops.fill(false)
            }
        }
    }

    @Synchronized
    fun forwardTab(count: Int = 1) {
        ensureTabStopsCapacity(cols)
        pendingWrap = false
        val n = count.coerceAtLeast(1)
        repeat(n) {
            var nextStop = -1
            for (c in (cursorCol + 1) until cols) {
                if (c < tabStops.size && tabStops[c]) {
                    nextStop = c
                    break
                }
            }
            if (nextStop != -1) {
                cursorCol = nextStop
            } else {
                cursorCol = (cols - 1).coerceAtLeast(0)
                return
            }
        }
    }

    @Synchronized
    fun backwardTab(count: Int = 1) {
        ensureTabStopsCapacity(cols)
        pendingWrap = false
        val n = count.coerceAtLeast(1)
        repeat(n) {
            var prevStop = -1
            for (c in (cursorCol - 1) downTo 0) {
                if (c < tabStops.size && tabStops[c]) {
                    prevStop = c
                    break
                }
            }
            if (prevStop != -1) {
                cursorCol = prevStop
            } else {
                cursorCol = 0
                return
            }
        }
    }

    /**
     * DECALN (`ESC # 8` - DEC Screen Alignment Test):
     * Resets scroll margins and origin mode, homes cursor to `(0, 0)`, and fills the active screen with `'E'`.
     */
    @Synchronized
    fun decaln() {
        originMode = false
        pendingWrap = false
        scrollTop = 0
        scrollBottom = (rows - 1).coerceAtLeast(0)
        cursorCol = 0
        cursorRow = 0
        val screen = activeScreen()
        for (r in 0 until rows) {
            val row = screen[r]
            row.clear()
            for (c in 0 until minOf(cols, row.capacity)) {
                row.chars[c] = 'E'
            }
        }
        markAllDirty()
    }

    @Synchronized
    fun resetDynamicPalette(index: Int? = null) {
        if (index == null) {
            dynamicPaletteOverrides.fill(null)
        } else if (index in 0..255) {
            dynamicPaletteOverrides[index] = null
        }
        markAllDirty()
    }

    /**
     * Immediately applies [newTheme] across the primary screen, alternate screen, and scrollback ring,
     * clearing any stale OSC 4/10/11/12 overrides and flushing the buffer version synchronously.
     */
    @Synchronized
    fun applyThemeChange(
        oldTheme: com.example.theme.RainglowTheme?,
        newTheme: com.example.theme.RainglowTheme
    ) {
        dynamicFgOverride = null
        dynamicBgOverride = null
        dynamicCursorOverride = null
        dynamicPaletteOverrides.fill(null)

        for (r in 0 until rows) {
            com.example.theme.ThemeRenderPalette.remapRowPaletteInPlace(primaryScreen[r], oldTheme, newTheme)
            com.example.theme.ThemeRenderPalette.remapRowPaletteInPlace(alternateScreen[r], oldTheme, newTheme)
        }
        for (i in 0 until scrollbackSize) {
            val sbRow = scrollbackRing[(scrollbackHead + i) % ringCapacity]
            if (sbRow != null) {
                com.example.theme.ThemeRenderPalette.remapRowPaletteInPlace(sbRow, oldTheme, newTheme)
            }
        }
        val current = dirtyRows
        for (i in current.indices) {
            current[i] = true
        }
        bufferVersion++
        flushFrameImmediately()
    }

    /**
     * Encodes a terminal focus event (`CSI I` on focus in, `CSI O` on focus out) when
     * `DECSET 1004` ([focusReportingMode]) is enabled.
     */
    fun encodeFocusEvent(focused: Boolean): ByteArray? {
        if (!focusReportingMode) return null
        return (if (focused) "\u001b[I" else "\u001b[O").toByteArray(Charsets.UTF_8)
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
        pendingWrap = false
        applicationCursorKeysMode = false
        modifyOtherKeysMode = 0
        scrollTop = 0
        scrollBottom = (rows - 1).coerceAtLeast(0)
        cursorCol = 0
        cursorRow = 0
        g0Charset = 'B'
        g1Charset = 'B'
        useG1Charset = false
        lastGraphicCodePoint = 0
        savedCursorState = SavedCursorState()
        markAllDirty()
    }

    /**
     * Full Terminal Reset (`RIS` - `ESC c`).
     * Resets all terminal modes, SGR overrides, tab stops, OSC 8 hyperlinks, and OSC 7501 tasks,
     * switches back to the primary screen, and clears the screen grid.
     */
    @Synchronized
    fun fullReset() {
        setAlternateBuffer(false)
        softReset()
        resetTabStops()
        dynamicFgOverride = null
        dynamicBgOverride = null
        dynamicCursorOverride = null
        resetDynamicPalette()
        bracketedPasteMode = false
        mouseTrackingMode = 0
        sgrMouseMode = false
        focusReportingMode = false
        alternateScrollMode = false
        synchronizedOutputMode = false
        resetHyperlinks()
        oscState.clearAll7501Tasks()
        oscState.updateProgress9(Osc9ProgressMode.HIDDEN, 0)
        oscState.resetSbquery()
        for (r in 0 until rows) {
            primaryScreen[r].clear()
            alternateScreen[r].clear()
        }
        for (i in 0 until scrollbackSize) {
            getScrollbackRowAt(i)?.hyperlinkIds?.fill(0)
        }
        cursorRow = 0
        cursorCol = 0
        markAllDirty()
    }

    // Rich OSC protocol state (OSC 7501, 3008, 21337, 1337, 133, 99, 88, 52, 9;4)
    val oscState = TerminalOscState()

    private fun createPrimitiveScreen(cols: Int, rows: Int): Array<PrimitiveTerminalRow> = Array(rows) { PrimitiveTerminalRow(cols) }

    private fun activeScreen(): Array<PrimitiveTerminalRow> = if (isAlternateBuffer) alternateScreen else primaryScreen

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
     * - While `DECSET 2026` ([synchronizedOutputMode]) is active (up to [SYNC_OUTPUT_TIMEOUT_MS]),
     *   snapshots are buffered until `CSI ? 2026 l` or timeout.
     * - Otherwise, if >= 16ms has elapsed since the last UI frame, dispatches immediately.
     */
    fun notifyVersionChanged() {
        val v = ++bufferVersion
        val now = System.currentTimeMillis()
        if (synchronizedOutputMode) {
            if (now - syncOutputStartedAtMs < SYNC_OUTPUT_TIMEOUT_MS) {
                hasPendingUiFrame = true
                return
            } else {
                // Safety timeout expired: exit synchronized output mode and flush
                synchronizedOutputMode = false
                return
            }
        }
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

    private fun scheduleSyncOutputSafetyTimeout() {
        syncOutputTimeoutJob?.cancel()
        syncOutputTimeoutJob = frameBatchScope.launch {
            delay(SYNC_OUTPUT_TIMEOUT_MS)
            if (synchronizedOutputMode) {
                synchronizedOutputMode = false
            }
        }
    }

    private fun scheduleNext60FpsTick(delayMs: Long) {
        if (scheduledFrameJob?.isActive == true) return
        scheduledFrameJob = frameBatchScope.launch {
            delay(delayMs.coerceIn(1L, FRAME_INTERVAL_60FPS_MS))
            if (hasPendingUiFrame && !synchronizedOutputMode) {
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
        kittyGraphics.close()
        scheduledFrameJob?.cancel()
        syncOutputTimeoutJob?.cancel()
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

        val oldCols = cols
        val oldRows = rows
        ensureTabStopsCapacity(newCols)

        val newAlternate = Array(newRows) { r ->
            if (r < oldRows) {
                alternateScreen[r].apply { ensureCapacity(newCols) }
            } else {
                PrimitiveTerminalRow(newCols)
            }
        }

        if (newCols != oldCols) {
            reflowPrimaryAndScrollback(oldCols, oldRows, newCols, newRows)
        } else {
            primaryScreen = Array(newRows) { r ->
                if (r < oldRows) {
                    primaryScreen[r].apply { ensureCapacity(newCols) }
                } else {
                    PrimitiveTerminalRow(newCols)
                }
            }
            cursorCol = cursorCol.coerceIn(0, (newCols - 1).coerceAtLeast(0))
            cursorRow = cursorRow.coerceIn(0, (newRows - 1).coerceAtLeast(0))
        }

        alternateScreen = newAlternate
        cols = newCols
        rows = newRows
        scrollTop = 0
        scrollBottom = newRows - 1
        dirtyRows = BooleanArray(newRows) { true }
        markAllDirty()
        return true
    }

    private fun reflowPrimaryAndScrollback(
        oldCols: Int,
        oldRows: Int,
        newCols: Int,
        newRows: Int
    ) {
        // Find the last active row on the primary screen so trailing empty screen rows aren't pushed into scrollback
        var lastActivePrimary = cursorRow.coerceIn(0, (oldRows - 1).coerceAtLeast(0))
        for (r in oldRows - 1 downTo 0) {
            val row = primaryScreen[r]
            if (row.wrapped || row.lastContentColExclusive(oldCols) > 0) {
                if (r > lastActivePrimary) lastActivePrimary = r
                break
            }
        }

        val totalInputRows = scrollbackSize + (lastActivePrimary + 1)
        val cursorInputRowIdx = scrollbackSize + cursorRow.coerceIn(0, lastActivePrimary)

        val reflowedRows = ArrayList<PrimitiveTerminalRow>(totalInputRows.coerceAtLeast(newRows))
        var newCursorReflowedRow = 0
        var newCursorCol = cursorCol.coerceIn(0, (newCols - 1).coerceAtLeast(0))
        var newPendingWrap = false

        var inputIdx = 0
        while (inputIdx < totalInputRows) {
            // Collect all physical rows belonging to the current logical line (connected by `wrapped == true`)
            val logicalStartIdx = inputIdx
            while (inputIdx < totalInputRows) {
                val physRow = if (inputIdx < scrollbackSize) {
                    getScrollbackRowAt(inputIdx) ?: PrimitiveTerminalRow(oldCols)
                } else {
                    primaryScreen[inputIdx - scrollbackSize]
                }
                val isWrapped = physRow.wrapped && (inputIdx + 1 < totalInputRows)
                inputIdx++
                if (!isWrapped) break
            }
            val logicalEndExclusive = inputIdx

            // Re-pack cells across [logicalStartIdx, logicalEndExclusive) into rows of width `newCols`
            var destRow = PrimitiveTerminalRow(newCols)
            var destCol = 0
            var wroteAnyCells = false
            var cursorMatchedInLine = false

            for (rIdx in logicalStartIdx until logicalEndExclusive) {
                val srcRow = if (rIdx < scrollbackSize) {
                    getScrollbackRowAt(rIdx) ?: PrimitiveTerminalRow(oldCols)
                } else {
                    primaryScreen[rIdx - scrollbackSize]
                }
                val isLastSegment = (rIdx == logicalEndExclusive - 1)
                val contentEnd = if (!isLastSegment) {
                    srcRow.wrappedContentLength(oldCols)
                } else {
                    srcRow.lastContentColExclusive(oldCols)
                }
                val effectiveEnd = if (rIdx == cursorInputRowIdx) {
                    maxOf(contentEnd, minOf(oldCols, cursorCol))
                } else {
                    contentEnd
                }

                var c = 0
                while (c < effectiveEnd) {
                    val flags = srcRow.styleFlags[c]
                    if ((flags and STYLE_WIDE_SPACER) != 0) {
                        c++
                        continue
                    }
                    val cellWidth = if ((flags and STYLE_WIDE_LEAD) != 0) 2 else 1

                    if (destCol + cellWidth > newCols) {
                        destRow.wrapped = true
                        reflowedRows.add(destRow)
                        destRow = PrimitiveTerminalRow(newCols)
                        destCol = 0
                    }

                    if (rIdx == cursorInputRowIdx && c == cursorCol && !cursorMatchedInLine) {
                        newCursorReflowedRow = reflowedRows.size
                        newCursorCol = destCol
                        newPendingWrap = false
                        cursorMatchedInLine = true
                    }

                    if (c < contentEnd) {
                        destRow.copyCellFrom(srcRow, c, destCol)
                        if (cellWidth == 2 && destCol + 1 < newCols) {
                            if (c + 1 < srcRow.capacity) {
                                destRow.copyCellFrom(srcRow, c + 1, destCol + 1)
                            } else {
                                destRow.chars[destCol + 1] = ' '
                                destRow.styleFlags[destCol + 1] = (flags and STYLE_WIDE_LEAD.inv()) or STYLE_WIDE_SPACER
                            }
                        }
                        wroteAnyCells = true
                    }

                    destCol += cellWidth
                    c += cellWidth
                }

                if (rIdx == cursorInputRowIdx && !cursorMatchedInLine) {
                    newCursorReflowedRow = reflowedRows.size
                    if (destCol >= newCols) {
                        newCursorCol = (newCols - 1).coerceAtLeast(0)
                        newPendingWrap = autoWrapMode
                    } else {
                        newCursorCol = destCol.coerceIn(0, (newCols - 1).coerceAtLeast(0))
                        newPendingWrap = false
                    }
                    cursorMatchedInLine = true
                }
            }

            destRow.wrapped = false
            reflowedRows.add(destRow)
            @Suppress("UNUSED_VALUE")
            wroteAnyCells = false
        }

        if (reflowedRows.size <= newRows) {
            scrollbackRing.fill(null)
            scrollbackHead = 0
            scrollbackSize = 0
            primaryScreen = Array(newRows) { r ->
                if (r < reflowedRows.size) reflowedRows[r] else PrimitiveTerminalRow(newCols)
            }
            cursorRow = newCursorReflowedRow.coerceIn(0, (newRows - 1).coerceAtLeast(0))
            cursorCol = newCursorCol.coerceIn(0, (newCols - 1).coerceAtLeast(0))
            pendingWrap = newPendingWrap
        } else {
            val overflow = reflowedRows.size - newRows
            val newSbSize = minOf(overflow, ringCapacity)
            val sbStart = overflow - newSbSize
            scrollbackRing.fill(null)
            for (i in 0 until newSbSize) {
                scrollbackRing[i] = reflowedRows[sbStart + i]
            }
            scrollbackHead = 0
            scrollbackSize = newSbSize
            totalScrolledRows = maxOf(totalScrolledRows, overflow.toLong())

            primaryScreen = Array(newRows) { r ->
                reflowedRows[overflow + r]
            }
            cursorRow = (newCursorReflowedRow - overflow).coerceIn(0, (newRows - 1).coerceAtLeast(0))
            cursorCol = newCursorCol.coerceIn(0, (newCols - 1).coerceAtLeast(0))
            pendingWrap = newPendingWrap
        }
        scrollOffset = scrollOffset.coerceIn(0, scrollbackSize)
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
        pendingWrap = false
        cursorCol = 0
        cursorRow = if (originMode) scrollTop else 0
    }

    @Synchronized
    fun setAlternateBuffer(enabled: Boolean) {
        if (isAlternateBuffer != enabled) {
            isAlternateBuffer = enabled
            alternateActiveHyperlinkId = 0
            pendingWrap = false
            scrollTop = 0
            scrollBottom = rows - 1
            if (enabled) {
                for (r in 0 until rows) {
                    alternateScreen[r].clear()
                }
            } else {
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
        writeCodePointPrimitive(
            codePoint = c.code,
            fgArgbColor = fgArgbColor,
            bgArgbColor = bgArgbColor,
            packedStyleFlags = packedStyleFlags,
            underlineArgbColor = underlineArgbColor
        )
    }

    /**
     * Unicode code-point & grapheme-aware cell writer supporting:
     * - `wcwidth == 0` combining marks, variation selectors, and ZWJ sequences (appended to the previous cell).
     * - `wcwidth == 2` wide CJK/emoji characters (advancing `cursorCol` by 2 with a trailing spacer continuation cell
     *   and cleaning up partially overwritten wide characters).
     * - `wcwidth == 1` standard characters.
     */
    @Synchronized
    fun writeCodePointPrimitive(
        codePoint: Int,
        fgArgbColor: Int,
        bgArgbColor: Int,
        packedStyleFlags: Int,
        underlineArgbColor: Int = 0
    ) {
        when (codePoint) {
            '\r'.code -> {
                pendingWrap = false
                cursorCol = 0
                return
            }
            '\n'.code, '\u000b'.code, '\u000c'.code -> {
                val screen = activeScreen()
                if (cursorRow in 0 until rows) {
                    screen[cursorRow].wrapped = false
                }
                pendingWrap = false
                newLine()
                return
            }
            '\b'.code, '\u007f'.code -> {
                pendingWrap = false
                if (cursorCol > 0) cursorCol--
                return
            }
            '\t'.code -> {
                forwardTab(1)
                return
            }
            '\u000e'.code -> {
                // SO (Shift Out): activate G1 character set
                useG1Charset = true
                return
            }
            '\u000f'.code -> {
                // SI (Shift In): activate G0 character set
                useG1Charset = false
                return
            }
            '\u0007'.code -> {
                return
            }
        }

        if (codePoint < 0x20) return

        lastGraphicCodePoint = codePoint

        val activeCharset = if (useG1Charset) g1Charset else g0Charset
        val mappedCodePoint = if (activeCharset == '0' && codePoint in 0x60..0x7E) {
            translateDecSpecialGraphic(codePoint.toChar()).code
        } else {
            codePoint
        }

        val screen = activeScreen()
        if (cursorRow !in 0 until rows) return

        val charWidth = wcwidth(mappedCodePoint)

        // Check if this is a zero-width combining mark/ZWJ or follows a ZWJ on the preceding cell
        if (charWidth == 0 || isPrecedingCellEndingWithZwj(screen[cursorRow])) {
            val row = screen[cursorRow]
            val targetCol = findPreviousBaseCol(row, cursorCol)
            if (targetCol in 0 until row.capacity) {
                val baseGrapheme = row.graphemes[targetCol] ?: row.chars[targetCol].toString()
                val appended = baseGrapheme + String(Character.toChars(mappedCodePoint))
                row.graphemes[targetCol] = appended
                val currentDirty = dirtyRows
                if (cursorRow in currentDirty.indices) currentDirty[cursorRow] = true
                bufferVersion++
            }
            return
        }

        if (charWidth == 2) {
            if (pendingWrap) {
                if (autoWrapMode) {
                    screen[cursorRow].wrapped = true
                    pendingWrap = false
                    cursorCol = 0
                    index()
                } else {
                    pendingWrap = false
                    cursorCol = (cols - 2).coerceAtLeast(0)
                }
            } else if (cursorCol >= cols - 1) {
                // Only 1 column remains at the right margin: a 2-column character must wrap or clamp
                if (autoWrapMode) {
                    if (cursorCol == cols - 1) {
                        val currentRow = screen[cursorRow]
                        if (cursorCol < currentRow.capacity) {
                            cleanupOverwrittenWideCell(currentRow, cursorCol)
                            currentRow.clearCell(cursorCol)
                        }
                    }
                    screen[cursorRow].wrapped = true
                    pendingWrap = false
                    cursorCol = 0
                    index()
                } else {
                    cursorCol = (cols - 2).coerceAtLeast(0)
                }
            }

            if (cursorRow in 0 until rows && cursorCol in 0 until cols) {
                val row = screen[cursorRow]
                if (cursorCol < row.capacity) {
                    if (insertMode) {
                        shiftRowRight(row, cursorCol, 2)
                    } else {
                        cleanupOverwrittenWideCell(row, cursorCol)
                        if (cursorCol + 1 < row.capacity) {
                            cleanupOverwrittenWideCell(row, cursorCol + 1)
                        }
                    }

                    val isSupplementary = mappedCodePoint > 0xFFFF
                    val leadChar = if (isSupplementary) {
                        Character.highSurrogate(
                            mappedCodePoint
                        )
                    } else {
                        mappedCodePoint.toChar()
                    }
                    val graphemeStr = if (isSupplementary) String(Character.toChars(mappedCodePoint)) else null

                    val currentLinkId = activeHyperlinkId
                    row.chars[cursorCol] = leadChar
                    row.graphemes[cursorCol] = graphemeStr
                    row.fgArgb[cursorCol] = fgArgbColor
                    row.bgArgb[cursorCol] = bgArgbColor
                    row.underlineArgb[cursorCol] = underlineArgbColor
                    row.styleFlags[cursorCol] = packedStyleFlags or STYLE_WIDE_LEAD
                    row.hyperlinkIds[cursorCol] = currentLinkId

                    if (cursorCol + 1 < row.capacity && cursorCol + 1 < cols) {
                        row.chars[cursorCol + 1] = ' '
                        row.graphemes[cursorCol + 1] = null
                        row.fgArgb[cursorCol + 1] = fgArgbColor
                        row.bgArgb[cursorCol + 1] = bgArgbColor
                        row.underlineArgb[cursorCol + 1] = underlineArgbColor
                        row.styleFlags[cursorCol + 1] = packedStyleFlags or STYLE_WIDE_SPACER
                        row.hyperlinkIds[cursorCol + 1] = currentLinkId
                    }
                }

                val currentDirty = dirtyRows
                if (cursorRow in currentDirty.indices) {
                    currentDirty[cursorRow] = true
                }
                if (cursorCol + 2 >= cols) {
                    cursorCol = (cols - 1).coerceAtLeast(0)
                    pendingWrap = autoWrapMode
                } else {
                    cursorCol += 2
                    pendingWrap = false
                }
                bufferVersion++
            }
            return
        }

        // Standard width == 1 character
        if (pendingWrap) {
            if (autoWrapMode) {
                screen[cursorRow].wrapped = true
                pendingWrap = false
                cursorCol = 0
                index()
            } else {
                pendingWrap = false
                cursorCol = (cols - 1).coerceAtLeast(0)
            }
        } else if (cursorCol >= cols) {
            if (autoWrapMode) {
                screen[cursorRow].wrapped = true
                cursorCol = 0
                index()
            } else {
                cursorCol = (cols - 1).coerceAtLeast(0)
            }
        }

        if (cursorRow in 0 until rows && cursorCol in 0 until cols) {
            val row = screen[cursorRow]
            if (cursorCol < row.capacity) {
                if (insertMode) {
                    shiftRowRight(row, cursorCol, 1)
                } else {
                    cleanupOverwrittenWideCell(row, cursorCol)
                }
                val isSupplementary = mappedCodePoint > 0xFFFF
                row.chars[cursorCol] = if (isSupplementary) Character.highSurrogate(mappedCodePoint) else mappedCodePoint.toChar()
                row.graphemes[cursorCol] = if (isSupplementary) String(Character.toChars(mappedCodePoint)) else null
                row.fgArgb[cursorCol] = fgArgbColor
                row.bgArgb[cursorCol] = bgArgbColor
                row.underlineArgb[cursorCol] = underlineArgbColor
                row.styleFlags[cursorCol] = packedStyleFlags
                row.hyperlinkIds[cursorCol] = activeHyperlinkId
            }

            val currentDirty = dirtyRows
            if (cursorRow in currentDirty.indices) {
                currentDirty[cursorRow] = true
            }
            if (cursorCol >= cols - 1) {
                cursorCol = (cols - 1).coerceAtLeast(0)
                pendingWrap = autoWrapMode
            } else {
                cursorCol++
                pendingWrap = false
            }
            bufferVersion++
        }
    }

    private fun shiftRowRight(row: PrimitiveTerminalRow, startCol: Int, count: Int) {
        val n = count.coerceIn(1, cols - startCol)
        cleanupOverwrittenWideCell(row, startCol)
        for (c in cols - 1 downTo startCol + n) {
            row.copyCell(c - n, c)
        }
        row.clearRange(startCol, (startCol + n).coerceAtMost(cols))
    }

    private fun findPreviousBaseCol(row: PrimitiveTerminalRow, currentCol: Int): Int {
        if (currentCol <= 0 && !pendingWrap) return 0
        val prev = if (pendingWrap) {
            currentCol.coerceIn(0, (row.capacity - 1).coerceAtLeast(0))
        } else {
            (currentCol - 1).coerceIn(0, (row.capacity - 1).coerceAtLeast(0))
        }
        return if (prev >= 1 && (row.styleFlags[prev] and STYLE_WIDE_SPACER) != 0) {
            prev - 1
        } else {
            prev
        }
    }

    private fun isPrecedingCellEndingWithZwj(row: PrimitiveTerminalRow): Boolean {
        if (cursorCol <= 0 && !pendingWrap) return false
        if (row.capacity <= 0) return false
        val baseCol = findPreviousBaseCol(row, cursorCol)
        if (baseCol !in 0 until row.capacity) return false
        val g = row.graphemes[baseCol] ?: return false
        return g.endsWith('\u200D')
    }

    /**
     * When overwriting half of an existing 2-column wide character at [col], clears the other
     * orphaned half so broken wide-char fragments never linger in the row buffer.
     */
    private fun cleanupOverwrittenWideCell(row: PrimitiveTerminalRow, col: Int) {
        if (col !in 0 until row.capacity) return
        val flags = row.styleFlags[col]
        if ((flags and STYLE_WIDE_SPACER) != 0 && col - 1 >= 0) {
            row.clearCell(col - 1)
        } else if ((flags and STYLE_WIDE_LEAD) != 0 && col + 1 < row.capacity) {
            row.clearCell(col + 1)
        }
    }

    /**
     * Line Feed (`LF` / `VT` / `FF`). Preserves [cursorCol] unless [lineFeedNewLineMode] (`LNM`,
     * ANSI mode 20) is explicitly enabled.
     */
    @Synchronized
    fun newLine() {
        pendingWrap = false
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
        pendingWrap = false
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
        pendingWrap = false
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
        pendingWrap = false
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
        pendingWrap = false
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
            totalScrolledRows++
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
        pendingWrap = false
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
        pendingWrap = false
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
        pendingWrap = false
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
        pendingWrap = false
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
        pendingWrap = false
        val screen = activeScreen()
        if (cursorRow !in 0 until rows || cursorCol !in 0 until cols) return
        val end = (cursorCol + count.coerceAtLeast(1)).coerceAtMost(cols)
        screen[cursorRow].clearRange(cursorCol, end)
        markDirty(cursorRow)
    }

    @Synchronized
    fun saveCursor(
        fgColor: Color? = null,
        bgColor: Color? = null,
        underlineColor: Color? = null,
        isBold: Boolean = false,
        isDim: Boolean = false,
        isItalic: Boolean = false,
        isUnderline: Boolean = false,
        isDoubleUnderline: Boolean = false,
        isUndercurl: Boolean = false,
        isDottedUnderline: Boolean = false,
        isDashedUnderline: Boolean = false,
        isOverline: Boolean = false,
        isStrikethrough: Boolean = false,
        isInverse: Boolean = false,
        isBlink: Boolean = false,
        isConcealed: Boolean = false
    ) {
        savedCursorState = SavedCursorState(
            cursorCol = cursorCol,
            cursorRow = cursorRow,
            g0Charset = g0Charset,
            g1Charset = g1Charset,
            useG1Charset = useG1Charset,
            originMode = originMode,
            pendingWrap = pendingWrap,
            fgColor = fgColor,
            bgColor = bgColor,
            underlineColor = underlineColor,
            isBold = isBold,
            isDim = isDim,
            isItalic = isItalic,
            isUnderline = isUnderline,
            isDoubleUnderline = isDoubleUnderline,
            isUndercurl = isUndercurl,
            isDottedUnderline = isDottedUnderline,
            isDashedUnderline = isDashedUnderline,
            isOverline = isOverline,
            isStrikethrough = isStrikethrough,
            isInverse = isInverse,
            isBlink = isBlink,
            isConcealed = isConcealed
        )
    }

    @Synchronized
    fun restoreCursor(): SavedCursorState {
        val state = savedCursorState
        originMode = state.originMode
        cursorCol = state.cursorCol.coerceIn(0, (cols - 1).coerceAtLeast(0))
        cursorRow = state.cursorRow.coerceIn(effectiveMinRow, effectiveMaxRow)
        g0Charset = state.g0Charset
        g1Charset = state.g1Charset
        useG1Charset = state.useG1Charset
        pendingWrap = state.pendingWrap
        markDirty(cursorRow)
        return state
    }

    internal fun getScrollbackRowAt(logicalIndex: Int): PrimitiveTerminalRow? {
        if (logicalIndex !in 0 until scrollbackSize) return null
        val physicalIndex = (scrollbackHead + logicalIndex) % ringCapacity
        return scrollbackRing[physicalIndex]
    }

    /**
     * Retrieves the [PrimitiveTerminalRow] at [absoluteRow] from scrollback or active screen.
     * Returns `null` if [absoluteRow] has been pruned or is beyond the screen row limit.
     */
    @Synchronized
    fun getRowAtAbsolute(absoluteRow: Long, preferPrimary: Boolean = true): PrimitiveTerminalRow? {
        val oldestScrollbackAbsRow = totalScrolledRows - scrollbackSize
        if (absoluteRow < oldestScrollbackAbsRow) return null
        if (absoluteRow < totalScrolledRows) {
            val logicalIdx = (absoluteRow - oldestScrollbackAbsRow).toInt()
            return getScrollbackRowAt(logicalIdx)
        }
        val screenIdx = (absoluteRow - totalScrolledRows).toInt()
        if (screenIdx in 0 until rows) {
            val screen = if (isAlternateBuffer && !preferPrimary) alternateScreen else primaryScreen
            return screen[screenIdx]
        }
        return null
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
        val isSpacer = (flags and STYLE_WIDE_SPACER) != 0
        val isWideLead = (flags and STYLE_WIDE_LEAD) != 0
        val rawChar = if (isSpacer) ' ' else prim.chars[col]
        val graphemeStr = when {
            isSpacer -> ""
            prim.graphemes[col] != null -> prim.graphemes[col]!!
            else -> rawChar.toString()
        }
        return TerminalCell(
            char = rawChar,
            grapheme = graphemeStr,
            width = when {
                isSpacer -> 0
                isWideLead -> 2
                else -> 1
            },
            isWideSpacer = isSpacer,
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
            isConcealed = (flags and STYLE_CONCEAL) != 0,
            hyperlinkId = prim.hyperlinkIds[col],
            hyperlinkUri = getHyperlinkUri(prim.hyperlinkIds[col])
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

    /**
     * Returns the [TerminalCell] at `(scrollbackIndex, col)` inside the scrollback ring buffer
     * (`0` = oldest retained scrollback row, `scrollbackSize - 1` = most recently scrolled row).
     */
    @Synchronized
    fun getScrollbackCell(scrollbackIndex: Int, col: Int): TerminalCell? {
        val prim = getScrollbackRowAt(scrollbackIndex) ?: return null
        val safeCol = col.coerceIn(0, (prim.capacity - 1).coerceAtLeast(0))
        return buildCellFromPrimitive(prim, safeCol)
    }

    @Synchronized
    fun getScrollbackLinesCount(): Int = scrollbackSize

    @Synchronized
    fun currentAbsoluteRow(): Int = (totalScrolledRows + cursorRow).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    @Synchronized
    fun currentAbsoluteRowLong(): Long = totalScrolledRows + cursorRow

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
        val desiredOffset = (totalScrolledRows - absRow.toLong()).coerceIn(0L, scrollbackSize.toLong()).toInt()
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
                if ((row.styleFlags[c] and STYLE_WIDE_SPACER) != 0) continue
                val g = row.graphemes[c]
                if (g != null) {
                    sb.append(g)
                } else {
                    sb.append(row.chars[c])
                }
            }
            if (r < r2) sb.append('\n')
        }
        return sb.toString().trimEnd()
    }
}

package com.example.ui.components

import androidx.compose.ui.geometry.Offset
import com.example.kitty.TerminalBuffer
import com.example.ui.terminal.HoldSwipeDestination
import com.example.ui.terminal.resolveMediumHoldSwipeDestination
import kotlin.math.abs

/**
 * Outcome of a long-press gesture after pointer release (Phase 14 & Phase 15):
 * - [OpenContextMenu]: Finger lifted within drag slop -> opens the contextual popup menu at [touchOffset].
 * - [HoldSwipe]: Finger dragged horizontally past slop -> triggers tab switch or menu/settings navigation
 *   without flashing the popup menu.
 * - [Cancelled]: Gesture was cancelled or consumed elsewhere.
 */
sealed interface LongPressGestureOutcome {
    data class OpenContextMenu(val touchOffset: Offset) : LongPressGestureOutcome
    data class HoldSwipe(val destination: HoldSwipeDestination) : LongPressGestureOutcome
    data object Cancelled : LongPressGestureOutcome
}

/**
 * Pure gesture state helper for Phase 14 & 15 that distinguishes a stationary long-press release
 * (which opens the context menu) from a long-press horizontal drag (which switches tabs or opens drawers).
 */
fun resolveLongPressGestureOutcome(
    touchOffset: Offset,
    totalDragX: Float,
    totalDragY: Float,
    swipeAlreadyTriggered: Boolean,
    tabIds: List<String>,
    activeTabId: String,
    dragSlopPx: Float = 24f,
    swipeThresholdPx: Float = 36f
): LongPressGestureOutcome {
    if (swipeAlreadyTriggered || abs(totalDragX) >= swipeThresholdPx) {
        val dest = resolveMediumHoldSwipeDestination(
            tabIds = tabIds,
            activeTabId = activeTabId,
            dragDeltaX = totalDragX,
            thresholdPx = swipeThresholdPx
        )
        return if (dest != HoldSwipeDestination.None) {
            LongPressGestureOutcome.HoldSwipe(dest)
        } else {
            LongPressGestureOutcome.Cancelled
        }
    }
    return if (abs(totalDragX) < dragSlopPx && abs(totalDragY) < dragSlopPx) {
        LongPressGestureOutcome.OpenContextMenu(touchOffset)
    } else {
        LongPressGestureOutcome.Cancelled
    }
}

/**
 * Deterministic touch gesture routing result for Phase 15 (`TerminalGestureController`).
 */
sealed interface GestureAction {
    data object FocusAndKeyboard : GestureAction
    data class SendMouseSequence(val sequence: String) : GestureAction
    data class LocalScrollbackPan(val rowsDelta: Int) : GestureAction
    data class AlternateScreenScroll(val rowsDelta: Int, val col1Based: Int, val row1Based: Int) : GestureAction
    data class OpenContextMenu(val touchOffset: Offset) : GestureAction
}

/**
 * Encodes and routes touch gestures according to terminal mouse reporting modes (`1000`, `1002`, `1003`, `1006`)
 * and multi-touch scrollback overrides.
 */
object TerminalGestureController {

    /**
     * Formats an SGR (`1006`) mouse sequence: `ESC [ < Cb ; Cx ; Cy M` (press) or `m` (release).
     */
    fun encodeSgrMouseEvent(
        buttonCode: Int,
        col1Based: Int,
        row1Based: Int,
        pressed: Boolean
    ): String {
        val safeCol = col1Based.coerceAtLeast(1)
        val safeRow = row1Based.coerceAtLeast(1)
        val suffix = if (pressed) 'M' else 'm'
        return "\u001b[<$buttonCode;$safeCol;$safeRow$suffix"
    }

    /**
     * Formats legacy X10/Normal (`1000`) mouse reporting sequence: `ESC [ M Cb Cx Cy`.
     */
    fun encodeNormalMouseEvent(
        buttonCode: Int,
        col1Based: Int,
        row1Based: Int
    ): String {
        val cb = (32 + buttonCode).coerceIn(32, 255).toChar()
        val cx = (32 + col1Based.coerceIn(1, 223)).toChar()
        val cy = (32 + row1Based.coerceIn(1, 223)).toChar()
        return "\u001b[M$cb$cx$cy"
    }

    /**
     * Routes a single-finger tap:
     * - If mouse tracking mode (`1000`, `1002`, or `1003`) is active, emits mouse press + release.
     * - Otherwise focuses the terminal and shows the soft keyboard.
     */
    fun routeTap(
        col1Based: Int,
        row1Based: Int,
        mouseTrackingMode: Int,
        sgrMouseMode: Boolean = true
    ): GestureAction {
        if (mouseTrackingMode == 1000 || mouseTrackingMode == 1002 || mouseTrackingMode == 1003) {
            val seq = if (sgrMouseMode) {
                encodeSgrMouseEvent(0, col1Based, row1Based, pressed = true) +
                    encodeSgrMouseEvent(0, col1Based, row1Based, pressed = false)
            } else {
                encodeNormalMouseEvent(0, col1Based, row1Based) +
                    encodeNormalMouseEvent(3, col1Based, row1Based)
            }
            return GestureAction.SendMouseSequence(seq)
        }
        return GestureAction.FocusAndKeyboard
    }

    /**
     * Routes a single-finger drag motion when `1002` (button-event tracking) or `1003` (any-event tracking) is active.
     */
    fun routeMouseDrag(
        col1Based: Int,
        row1Based: Int,
        mouseTrackingMode: Int,
        sgrMouseMode: Boolean = true
    ): GestureAction? {
        if (mouseTrackingMode == 1002 || mouseTrackingMode == 1003) {
            // Button 0 held during motion adds +32 to button code -> 32
            val seq = if (sgrMouseMode) {
                encodeSgrMouseEvent(32, col1Based, row1Based, pressed = true)
            } else {
                encodeNormalMouseEvent(32, col1Based, row1Based)
            }
            return GestureAction.SendMouseSequence(seq)
        }
        return null
    }

    /**
     * Routes a vertical pan gesture:
     * - Two-finger pan (`pointerCount >= 2`) ALWAYS scrolls local scrollback even when mouse reporting is active.
     * - Single-finger pan when mouse mode is active emits wheel up (`64`) / wheel down (`65`) events.
     * - Single-finger pan on alternate screen without mouse mode emits alternate screen scroll (`Up`/`Down` keys).
     * - Otherwise scrolls local scrollback.
     */
    fun routeVerticalPan(
        pointerCount: Int,
        rowsDelta: Int,
        col1Based: Int,
        row1Based: Int,
        mouseTrackingMode: Int,
        sgrMouseMode: Boolean = true,
        isAlternateBuffer: Boolean = false,
        alternateScrollMode: Boolean = true
    ): GestureAction {
        if (rowsDelta == 0) return GestureAction.LocalScrollbackPan(0)

        // Two-finger vertical pan always bypasses mouse mode to scroll local scrollback
        if (pointerCount >= 2) {
            return GestureAction.LocalScrollbackPan(rowsDelta)
        }

        if (mouseTrackingMode == 1000 || mouseTrackingMode == 1002 || mouseTrackingMode == 1003) {
            // rowsDelta > 0 means scrolling up into history (wheel up = button 64)
            // rowsDelta < 0 means scrolling down toward bottom (wheel down = button 65)
            val wheelButton = if (rowsDelta > 0) 64 else 65
            val count = abs(rowsDelta).coerceIn(1, 10)
            val sb = StringBuilder()
            repeat(count) {
                if (sgrMouseMode) {
                    sb.append(encodeSgrMouseEvent(wheelButton, col1Based, row1Based, pressed = true))
                } else {
                    sb.append(encodeNormalMouseEvent(wheelButton, col1Based, row1Based))
                }
            }
            return GestureAction.SendMouseSequence(sb.toString())
        }

        if (isAlternateBuffer && alternateScrollMode) {
            return GestureAction.AlternateScreenScroll(rowsDelta, col1Based, row1Based)
        }

        return GestureAction.LocalScrollbackPan(rowsDelta)
    }
}

/**
 * Cell coordinate on the visible terminal screen (`row` 0..rows-1, `col` 0..cols-1).
 */
data class TerminalCellCoord(
    val row: Int,
    val col: Int
) : Comparable<TerminalCellCoord> {
    override fun compareTo(other: TerminalCellCoord): Int {
        return if (row != other.row) row.compareTo(other.row) else col.compareTo(other.col)
    }
}

/**
 * Selection range on the terminal canvas with normalized [orderedStart] and [orderedEnd].
 */
data class TerminalSelectionRange(
    val start: TerminalCellCoord,
    val end: TerminalCellCoord
) {
    val orderedStart: TerminalCellCoord
        get() = if (start <= end) start else end

    val orderedEnd: TerminalCellCoord
        get() = if (start <= end) end else start

    fun containsCell(row: Int, col: Int): Boolean {
        val c = TerminalCellCoord(row, col)
        return c >= orderedStart && c <= orderedEnd
    }
}

/**
 * Handles double-tap word selection, triple-tap line selection, wide-character boundary alignment,
 * and text extraction for on-screen selection handles (Phase 15).
 */
object TerminalSelectionController {

    private fun isWordChar(ch: Char): Boolean {
        if (ch == '\u0000' || ch.isWhitespace()) return false
        return ch.isLetterOrDigit() || ch in "_-./~:@%+=$"
    }

    /**
     * Computes word selection boundaries around (`screenRow`, `col`), expanding across word characters
     * and ensuring wide characters (`STYLE_WIDE_CHAR` + `STYLE_WIDE_SPACER`) are never split.
     */
    fun selectWordAt(
        buffer: TerminalBuffer,
        screenRow: Int,
        col: Int
    ): TerminalSelectionRange {
        val safeRow = screenRow.coerceIn(0, (buffer.rows - 1).coerceAtLeast(0))
        val maxCol = (buffer.cols - 1).coerceAtLeast(0)
        var anchorCol = col.coerceIn(0, maxCol)

        val primRow = buffer.getVisiblePrimitiveRow(safeRow)
        val rowChars = primRow.chars
        val rowFlags = primRow.styleFlags

        // If tapped on a wide spacer cell, step left to its lead wide char cell
        if (anchorCol > 0 && (rowFlags[anchorCol] and TerminalBuffer.STYLE_WIDE_SPACER) != 0) {
            anchorCol--
        }

        val anchorChar = rowChars[anchorCol]
        val anchorIsWide = (rowFlags[anchorCol] and TerminalBuffer.STYLE_WIDE_LEAD) != 0

        if (anchorChar == '\u0000' || anchorChar == ' ') {
            return TerminalSelectionRange(
                TerminalCellCoord(safeRow, anchorCol),
                TerminalCellCoord(safeRow, anchorCol)
            )
        }

        // If tapped on a wide character (e.g. CJK ideograph), expand across contiguous wide chars or word chars
        var startCol = anchorCol
        while (startCol > 0) {
            var prevCol = startCol - 1
            if (prevCol > 0 && (rowFlags[prevCol] and TerminalBuffer.STYLE_WIDE_SPACER) != 0) {
                prevCol--
            }
            val prevChar = rowChars[prevCol]
            val prevIsWide = (rowFlags[prevCol] and TerminalBuffer.STYLE_WIDE_LEAD) != 0
            val shouldContinue = if (anchorIsWide) {
                prevIsWide && prevChar != '\u0000' && prevChar != ' '
            } else {
                isWordChar(prevChar) && !prevIsWide
            }
            if (shouldContinue) {
                startCol = prevCol
            } else {
                break
            }
        }

        var endCol = if (anchorIsWide && anchorCol + 1 <= maxCol && (rowFlags[anchorCol + 1] and TerminalBuffer.STYLE_WIDE_SPACER) != 0) {
            anchorCol + 1
        } else {
            anchorCol
        }

        while (endCol < maxCol) {
            val nextCol = endCol + 1
            val nextChar = rowChars[nextCol]
            val nextIsWide = (rowFlags[nextCol] and TerminalBuffer.STYLE_WIDE_LEAD) != 0
            val shouldContinue = if (anchorIsWide) {
                nextIsWide && nextChar != '\u0000' && nextChar != ' '
            } else {
                isWordChar(nextChar) && !nextIsWide
            }
            if (shouldContinue) {
                endCol = if (nextIsWide && nextCol + 1 <= maxCol && (rowFlags[nextCol + 1] and TerminalBuffer.STYLE_WIDE_SPACER) != 0) {
                    nextCol + 1
                } else {
                    nextCol
                }
            } else {
                break
            }
        }

        return TerminalSelectionRange(
            start = TerminalCellCoord(safeRow, startCol),
            end = TerminalCellCoord(safeRow, endCol)
        )
    }

    /**
     * Selects the full logical line at [screenRow] (including soft-wrapped continuation rows).
     */
    fun selectLineAt(
        buffer: TerminalBuffer,
        screenRow: Int
    ): TerminalSelectionRange {
        val maxRow = (buffer.rows - 1).coerceAtLeast(0)
        val maxCol = (buffer.cols - 1).coerceAtLeast(0)
        val safeRow = screenRow.coerceIn(0, maxRow)

        var startRow = safeRow
        while (startRow > 0 && buffer.getVisiblePrimitiveRow(startRow - 1).wrapped) {
            startRow--
        }

        var endRow = safeRow
        while (endRow < maxRow && buffer.getVisiblePrimitiveRow(endRow).wrapped) {
            endRow++
        }

        val endPrimRow = buffer.getVisiblePrimitiveRow(endRow)
        var lastNonSpaceCol = maxCol
        while (lastNonSpaceCol > 0) {
            val ch = endPrimRow.chars[lastNonSpaceCol]
            val spacer = (endPrimRow.styleFlags[lastNonSpaceCol] and TerminalBuffer.STYLE_WIDE_SPACER) != 0
            if ((ch != '\u0000' && ch != ' ') || spacer) {
                break
            }
            lastNonSpaceCol--
        }

        return TerminalSelectionRange(
            start = TerminalCellCoord(startRow, 0),
            end = TerminalCellCoord(endRow, lastNonSpaceCol)
        )
    }

    /**
     * Extracts the selected text from [buffer] within [range], skipping wide spacer cells and
     * rejoining soft-wrapped rows.
     */
    fun extractSelectedText(
        buffer: TerminalBuffer,
        range: TerminalSelectionRange
    ): String {
        val s = range.orderedStart
        val e = range.orderedEnd
        val maxRow = (buffer.rows - 1).coerceAtLeast(0)
        val maxCol = (buffer.cols - 1).coerceAtLeast(0)

        val sb = StringBuilder()
        for (r in s.row.coerceIn(0, maxRow)..e.row.coerceIn(0, maxRow)) {
            val primRow = buffer.getVisiblePrimitiveRow(r)
            val colStart = if (r == s.row) s.col.coerceIn(0, maxCol) else 0
            val colEnd = if (r == e.row) e.col.coerceIn(0, maxCol) else maxCol

            val rowSb = StringBuilder()
            for (c in colStart..colEnd) {
                val flags = primRow.styleFlags[c]
                if ((flags and TerminalBuffer.STYLE_WIDE_SPACER) != 0) continue
                val grapheme = primRow.graphemes[c]
                if (grapheme != null) {
                    rowSb.append(grapheme)
                } else {
                    val ch = primRow.chars[c]
                    rowSb.append(if (ch == '\u0000') ' ' else ch)
                }
            }

            val rowStr = if (r < e.row && !primRow.wrapped) {
                rowSb.toString().trimEnd(' ')
            } else if (r == e.row) {
                rowSb.toString().trimEnd(' ')
            } else {
                rowSb.toString()
            }

            sb.append(rowStr)
            if (r < e.row && !primRow.wrapped) {
                sb.append('\n')
            }
        }
        return sb.toString()
    }
}

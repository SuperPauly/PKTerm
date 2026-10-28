package com.example.ui.terminal

/**
 * Encodes terminal mouse tracking protocol sequences (X10 and SGR Mode 1006).
 */
object TerminalMouseReporter {

    const val BUTTON_LEFT = 0
    const val BUTTON_MIDDLE = 1
    const val BUTTON_RIGHT = 2
    const val BUTTON_MOTION_OFFSET = 32
    const val BUTTON_SCROLL_UP = 64
    const val BUTTON_SCROLL_DOWN = 65

    /**
     * Encodes a mouse button press event.
     * In SGR mode: `\u001b[<button;col;rowM`
     * In X10/Normal mode: `\u001b[M` + (button + 32) + (col + 32) + (row + 32)
     */
    fun encodePress(button: Int, col: Int, row: Int, sgrMode: Boolean): String {
        val safeCol = col.coerceAtLeast(1)
        val safeRow = row.coerceAtLeast(1)
        return if (sgrMode) {
            "\u001b[<$button;$safeCol;${safeRow}M"
        } else {
            val cb = ((button and 0x03) + 32).toChar()
            val cx = (safeCol.coerceIn(1, 223) + 32).toChar()
            val cy = (safeRow.coerceIn(1, 223) + 32).toChar()
            "\u001b[M$cb$cx$cy"
        }
    }

    /**
     * Encodes a mouse button release event.
     * In SGR mode: `\u001b[<button;col;rowm`
     * In X10/Normal mode: `\u001b[M` + (3 + 32) + (col + 32) + (row + 32)
     */
    fun encodeRelease(button: Int, col: Int, row: Int, sgrMode: Boolean): String {
        val safeCol = col.coerceAtLeast(1)
        val safeRow = row.coerceAtLeast(1)
        return if (sgrMode) {
            "\u001b[<$button;$safeCol;${safeRow}m"
        } else {
            val cb = (3 + 32).toChar()
            val cx = (safeCol.coerceIn(1, 223) + 32).toChar()
            val cy = (safeRow.coerceIn(1, 223) + 32).toChar()
            "\u001b[M$cb$cx$cy"
        }
    }

    /**
     * Encodes mouse motion with button held (Mode 1002/1003).
     * Button code is offset by 32.
     */
    fun encodeMotion(button: Int, col: Int, row: Int, sgrMode: Boolean): String {
        val safeCol = col.coerceAtLeast(1)
        val safeRow = row.coerceAtLeast(1)
        val motionButton = button + BUTTON_MOTION_OFFSET
        return if (sgrMode) {
            "\u001b[<$motionButton;$safeCol;${safeRow}M"
        } else {
            val cb = (motionButton + 32).toChar()
            val cx = (safeCol.coerceIn(1, 223) + 32).toChar()
            val cy = (safeRow.coerceIn(1, 223) + 32).toChar()
            "\u001b[M$cb$cx$cy"
        }
    }

    /**
     * Encodes a complete click (press followed immediately by release).
     */
    fun encodeClick(button: Int, col: Int, row: Int, sgrMode: Boolean): String {
        return encodePress(button, col, row, sgrMode) + encodeRelease(button, col, row, sgrMode)
    }

    /**
     * Encodes mouse wheel scroll up/down.
     */
    fun encodeWheel(isScrollUp: Boolean, col: Int, row: Int, sgrMode: Boolean): String {
        val button = if (isScrollUp) BUTTON_SCROLL_UP else BUTTON_SCROLL_DOWN
        val safeCol = col.coerceAtLeast(1)
        val safeRow = row.coerceAtLeast(1)
        return if (sgrMode) {
            "\u001b[<$button;$safeCol;${safeRow}M"
        } else {
            val cb = (button + 32).toChar()
            val cx = (safeCol.coerceIn(1, 223) + 32).toChar()
            val cy = (safeRow.coerceIn(1, 223) + 32).toChar()
            "\u001b[M$cb$cx$cy"
        }
    }

    fun shouldReportClick(trackingMode: Int): Boolean = trackingMode in 1000..1003
    fun shouldReportDrag(trackingMode: Int): Boolean = trackingMode in listOf(1002, 1003)
    fun shouldReportAllMotion(trackingMode: Int): Boolean = trackingMode == 1003
}

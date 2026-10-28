package com.example.ui.terminal

import com.example.kitty.PrimitiveTerminalRow
import com.example.kitty.TerminalBuffer

/**
 * Represents on-screen terminal text selection coordinates.
 */
data class TerminalSelection(
    val startCol: Int,
    val startRow: Int,
    val endCol: Int,
    val endRow: Int
) {
    val normalizedStartCol: Int
        get() = if (startRow < endRow || (startRow == endRow && startCol <= endCol)) startCol else endCol

    val normalizedStartRow: Int
        get() = minOf(startRow, endRow)

    val normalizedEndCol: Int
        get() = if (startRow < endRow || (startRow == endRow && startCol <= endCol)) endCol else startCol

    val normalizedEndRow: Int
        get() = maxOf(startRow, endRow)

    fun containsCell(col: Int, row: Int): Boolean {
        val sRow = normalizedStartRow
        val eRow = normalizedEndRow
        val sCol = normalizedStartCol
        val eCol = normalizedEndCol

        if (row < sRow || row > eRow) return false
        if (sRow == eRow) return col in sCol..eCol
        if (row == sRow) return col >= sCol
        if (row == eRow) return col <= eCol
        return true
    }
}

/**
 * Helper for extracting word boundaries, line boundaries, and text within selection ranges,
 * taking wide characters into account.
 */
object TerminalSelectionHelper {

    /**
     * Determines whether a character is part of a standard word token.
     */
    fun isWordChar(ch: Char): Boolean {
        return ch.isLetterOrDigit() || ch == '_' || ch == '-' || ch == '.' || ch == '/' || ch == '~' || ch == '$' || ch == '@'
    }

    /**
     * Finds the start (inclusive) and end (inclusive) column of the word at [col] on the given row text.
     * Respects wide character pairs where [isWideSpacer] marks the second half of a wide character.
     */
    fun findWordBoundary(
        rowText: String,
        col: Int,
        isWideSpacer: ((Int) -> Boolean)? = null
    ): IntRange {
        if (rowText.isEmpty()) return 0..0
        val maxCol = rowText.length - 1
        var targetCol = col.coerceIn(0, maxCol)

        // If tapped on the spacer column of a wide character, adjust target to the lead column
        if (isWideSpacer?.invoke(targetCol) == true && targetCol > 0) {
            targetCol--
        }

        val targetChar = rowText[targetCol]

        // If tapped on space or null character
        if (targetChar == ' ' || targetChar == '\u0000') {
            var start = targetCol
            var end = targetCol
            while (start > 0 && (rowText[start - 1] == ' ' || rowText[start - 1] == '\u0000')) {
                start--
            }
            while (end < maxCol && (rowText[end + 1] == ' ' || rowText[end + 1] == '\u0000')) {
                end++
            }
            return start..end
        }

        val isWord = isWordChar(targetChar)
        var start = targetCol
        var end = targetCol

        // Scan backward
        while (start > 0) {
            val prevCol = start - 1
            val isPrevSpacer = isWideSpacer?.invoke(prevCol) == true
            if (isPrevSpacer && prevCol > 0) {
                val leadCol = prevCol - 1
                val leadChar = rowText[leadCol]
                if (isWordChar(leadChar) == isWord) {
                    start = leadCol
                } else {
                    break
                }
            } else {
                val prevChar = rowText[prevCol]
                if (isWordChar(prevChar) == isWord) {
                    start = prevCol
                } else {
                    break
                }
            }
        }

        // Scan forward
        while (end < maxCol) {
            val nextCol = end + 1
            if (isWideSpacer?.invoke(nextCol) == true) {
                // Next is the spacer of a wide character starting at 'end'
                end = nextCol
                continue
            }
            val nextChar = rowText[nextCol]
            if (isWordChar(nextChar) == isWord) {
                end = nextCol
                // If this is a wide lead character, expand past its spacer
                if (nextCol < maxCol && isWideSpacer?.invoke(nextCol + 1) == true) {
                    end = nextCol + 1
                }
            } else {
                break
            }
        }

        return start..end
    }

    /**
     * Finds the start and end column (inclusive) of the non-empty line content at [rowText].
     */
    fun findLineBoundary(rowText: String): IntRange {
        if (rowText.isEmpty()) return 0..0
        val trimmedLen = rowText.trimEnd().length
        val end = if (trimmedLen > 0) trimmedLen - 1 else rowText.length - 1
        return 0..maxOf(0, end)
    }

    /**
     * Extracts text within the specified selection boundaries from [buffer].
     */
    fun extractSelectionText(buffer: TerminalBuffer, selection: TerminalSelection): String {
        val sRow = selection.normalizedStartRow
        val eRow = selection.normalizedEndRow
        val sCol = selection.normalizedStartCol
        val eCol = selection.normalizedEndCol

        val sb = StringBuilder()
        for (r in sRow..eRow) {
            if (r !in 0 until buffer.rows) continue
            val row = buffer.getVisiblePrimitiveRow(r)
            val lineLen = minOf(buffer.cols, row.capacity)
            val colStart = if (r == sRow) sCol.coerceIn(0, lineLen) else 0
            val colEnd = if (r == eRow) minOf(eCol, lineLen - 1) else (lineLen - 1)

            if (colStart <= colEnd && colStart < lineLen) {
                for (c in colStart..colEnd) {
                    if ((row.styleFlags[c] and TerminalBuffer.STYLE_WIDE_SPACER) != 0) continue
                    val g = row.graphemes[c]
                    if (g != null) {
                        sb.append(g)
                    } else {
                        val ch = row.chars[c]
                        if (ch != '\u0000') sb.append(ch) else sb.append(' ')
                    }
                }
            }
            if (r < eRow) sb.append('\n')
        }
        return sb.toString().trimEnd()
    }
}

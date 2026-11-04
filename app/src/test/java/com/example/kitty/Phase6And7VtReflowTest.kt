package com.example.kitty

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase6And7VtReflowTest {

    private fun rowText(row: PrimitiveTerminalRow, cols: Int): String {
        val sb = StringBuilder()
        val limit = minOf(cols, row.capacity)
        for (c in 0 until limit) {
            val ch = row.chars[c]
            if (ch != '\u0000') {
                sb.append(ch)
            }
        }
        return sb.toString().trimEnd()
    }

    @Test
    fun testRepAndDecawmOffKeepWritesAtRightMargin() {
        val buffer = TerminalBuffer(cols = 10, rows = 4)
        val parser = AnsiParser(buffer)

        // Standard REP: 'A' followed by CSI 3 b -> "AAAA"
        parser.processString("A\u001b[3b")
        assertEquals("AAAA", rowText(buffer.getVisiblePrimitiveRow(0), 10))
        assertEquals(4, buffer.cursorCol)

        // Reset via RIS (ESC c) and test 2-param CSI 65;3 b -> "AAAA" as specified in ROADMAP
        parser.processString("\u001bc")
        parser.processString("\u001b[65;3b")
        assertEquals("AAAA", rowText(buffer.getVisiblePrimitiveRow(0), 10))
        assertEquals(4, buffer.cursorCol)

        // Disable DECAWM (CSI ? 7 l) and write past column 9 (cols - 1)
        parser.processString("\u001bc")
        parser.processString("\u001b[?7l0123456789XYZ")
        assertFalse(buffer.autoWrapMode)
        assertEquals(0, buffer.cursorRow)
        assertEquals(9, buffer.cursorCol)
        assertEquals("012345678Z", rowText(buffer.getVisiblePrimitiveRow(0), 10))
        assertFalse(buffer.getVisiblePrimitiveRow(0).wrapped)
        assertEquals("", rowText(buffer.getVisiblePrimitiveRow(1), 10))
    }

    @Test
    fun testOscColorQueriesAndDynamicColorOverridesAndResets() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        val replies = mutableListOf<String>()
        val parser = AnsiParser(
            buffer = buffer,
            onResponseNeeded = { bytes -> replies.add(bytes.toString(Charsets.UTF_8)) }
        )

        // Query background color with ST terminator: ESC ] 11 ; ? ESC \
        parser.processString("\u001b]11;?\u001b\\")
        assertEquals(1, replies.size)
        assertTrue(
            "Expected OSC 11 reply with rgb:rrrr/gggg/bbbb and ST terminator, got: ${replies[0]}",
            replies[0].matches(Regex("^\u001b]11;rgb:[0-9a-f]{4}/[0-9a-f]{4}/[0-9a-f]{4}\u001b\\\\$"))
        )

        // Query foreground color with BEL terminator: ESC ] 10 ; ? BEL
        replies.clear()
        parser.processString("\u001b]10;?\u0007")
        assertEquals(1, replies.size)
        assertTrue(
            "Expected OSC 10 reply with BEL terminator",
            replies[0].matches(Regex("^\u001b]10;rgb:[0-9a-f]{4}/[0-9a-f]{4}/[0-9a-f]{4}\u0007$"))
        )

        // Dynamically set fg (10), bg (11), cursor (12), and palette 4 (index 5)
        replies.clear()
        parser.processString(
            "\u001b]10;#112233\u0007\u001b]11;rgb:aaaa/bbbb/cccc\u001b\\\u001b]12;#445566\u0007\u001b]4;5;#778899\u0007"
        )
        assertEquals(androidx.compose.ui.graphics.Color(0x11, 0x22, 0x33), buffer.dynamicFgOverride)
        assertEquals(androidx.compose.ui.graphics.Color(0xaa, 0xbb, 0xcc), buffer.dynamicBgOverride)
        assertEquals(androidx.compose.ui.graphics.Color(0x44, 0x55, 0x66), buffer.dynamicCursorOverride)
        assertEquals(androidx.compose.ui.graphics.Color(0x77, 0x88, 0x99), buffer.dynamicPaletteOverrides[5])

        // Query back OSC 11 and OSC 4;5
        parser.processString("\u001b]11;?\u001b\\\u001b]4;5;?\u0007")
        assertEquals("\u001b]11;rgb:aaaa/bbbb/cccc\u001b\\", replies[0])
        assertEquals("\u001b]4;5;rgb:7777/8888/9999\u0007", replies[1])

        // Reset via OSC 110, 111, 112, 104
        parser.processString("\u001b]110\u0007\u001b]111;\u001b\\\u001b]112\u0007\u001b]104;5\u0007")
        assertNull(buffer.dynamicFgOverride)
        assertNull(buffer.dynamicBgOverride)
        assertNull(buffer.dynamicCursorOverride)
        assertNull(buffer.dynamicPaletteOverrides[5])
    }

    @Test
    fun testTabStopsIrmDecalnDecomFocusAndSyncOutput() {
        val buffer = TerminalBuffer(cols = 20, rows = 5)
        val replies = mutableListOf<String>()
        val parser = AnsiParser(
            buffer = buffer,
            onResponseNeeded = { bytes -> replies.add(bytes.toString(Charsets.UTF_8)) }
        )

        // Tab stops: clear all (CSI 3 g), set stop at col 5 (ESC H), CHT (CSI I) and CBT (CSI Z)
        parser.processString("\u001b[3g\u001b[1;6H\u001bH\u001b[1;1H\u001b[I")
        assertEquals(5, buffer.cursorCol)
        parser.processString("\u001b[I") // next stop at right margin (19)
        assertEquals(19, buffer.cursorCol)
        parser.processString("\u001b[Z") // back to col 5
        assertEquals(5, buffer.cursorCol)

        // Insert Mode (IRM - CSI 4 h) shifts existing characters right
        parser.processString("\u001bc")
        parser.processString("BCDE\r\u001b[4hA\u001b[4l")
        assertEquals("ABCDE", rowText(buffer.getVisiblePrimitiveRow(0), 20))

        // Origin mode (DECOM - CSI ? 6 h) inside scroll region rows 2..4 (1-based)
        parser.processString("\u001bc")
        parser.processString("\u001b[2;4r\u001b[?6h\u001b[2;3HX\u001b[6n")
        assertTrue(buffer.originMode)
        // Row 2 relative to scrollTop(1) is absolute row index 2 (3rd row), 'X' written at col 2 advances cursorCol to 3
        assertEquals(2, buffer.cursorRow)
        assertEquals(3, buffer.cursorCol)
        assertEquals('X', buffer.getVisiblePrimitiveRow(2).chars[2])
        // CPR in origin mode reports relative row 2, col 4 (1-based after writing 'X')
        assertEquals("\u001b[2;4R", replies.last())

        // Focus reporting (DECSET 1004)
        replies.clear()
        parser.processString("\u001b[?1004h")
        assertTrue(buffer.focusReportingEnabled)
        parser.reportFocusChanged(true)
        parser.reportFocusChanged(false)
        assertEquals(listOf("\u001b[I", "\u001b[O"), replies)

        // Synchronized output (DECSET 2026)
        parser.processString("\u001b[?2026h")
        assertTrue(buffer.synchronizedOutputMode)
        parser.processString("\u001b[?2026l")
        assertFalse(buffer.synchronizedOutputMode)

        // DECALN (ESC # 8) fills screen with 'E' and homes cursor
        parser.processString("\u001b#8")
        assertEquals(0, buffer.cursorRow)
        assertEquals(0, buffer.cursorCol)
        assertEquals("EEEEEEEEEEEEEEEEEEEE", rowText(buffer.getVisiblePrimitiveRow(0), 20))
        assertEquals("EEEEEEEEEEEEEEEEEEEE", rowText(buffer.getVisiblePrimitiveRow(4), 20))
    }

    @Test
    fun testSoftWrap80CharLineAcross40ColsAndResizeTo80ColsReflowsIntoSingleLine() {
        val buffer = TerminalBuffer(cols = 40, rows = 6)
        val parser = AnsiParser(buffer)

        val line80 = (0 until 80).joinToString("") { ('A'.code + (it % 26)).toChar().toString() }
        parser.processString(line80)
        parser.processString("\r\nSECOND_LINE")

        // Before resize: 80-char line occupies row 0 (wrapped=true) and row 1 (wrapped=false)
        assertEquals(line80.substring(0, 40), rowText(buffer.getVisiblePrimitiveRow(0), 40))
        assertTrue(buffer.getVisiblePrimitiveRow(0).wrapped)
        assertEquals(line80.substring(40, 80), rowText(buffer.getVisiblePrimitiveRow(1), 40))
        assertFalse(buffer.getVisiblePrimitiveRow(1).wrapped)
        assertEquals("SECOND_LINE", rowText(buffer.getVisiblePrimitiveRow(2), 40))

        // Resize to 80 cols: soft-wrapped pair re-joins into a single 80-col row 0
        buffer.resize(newCols = 80, newRows = 6)
        assertEquals(line80, rowText(buffer.getVisiblePrimitiveRow(0), 80))
        assertFalse(buffer.getVisiblePrimitiveRow(0).wrapped)
        assertEquals("SECOND_LINE", rowText(buffer.getVisiblePrimitiveRow(1), 80))
        assertFalse(buffer.getVisiblePrimitiveRow(1).wrapped)

        // Resize back to 40 cols: re-splits cleanly into two 40-col rows with wrapped=true on row 0
        buffer.resize(newCols = 40, newRows = 6)
        assertEquals(line80.substring(0, 40), rowText(buffer.getVisiblePrimitiveRow(0), 40))
        assertTrue(buffer.getVisiblePrimitiveRow(0).wrapped)
        assertEquals(line80.substring(40, 80), rowText(buffer.getVisiblePrimitiveRow(1), 40))
        assertFalse(buffer.getVisiblePrimitiveRow(1).wrapped)
        assertEquals("SECOND_LINE", rowText(buffer.getVisiblePrimitiveRow(2), 40))
    }

    @Test
    fun testMonotonicAbsoluteRowContinuesIncrementingPast3000ScrollbackCap() {
        val buffer = TerminalBuffer(cols = 20, rows = 5)
        val parser = AnsiParser(buffer)

        var previousAbsRow = -1
        for (i in 0 until 3600) {
            parser.processString("line-$i\r\n")
            val absRow = buffer.currentAbsoluteRow()
            assertTrue("Expected monotonic increase at line $i ($absRow > $previousAbsRow)", absRow > previousAbsRow)
            previousAbsRow = absRow
        }

        // Scrollback size is capped at 3000, but totalScrolledRows and currentAbsoluteRow() exceed 3500
        assertEquals(3000, buffer.getScrollbackLinesCount())
        assertTrue(
            "Expected currentAbsoluteRow() > 3500, got ${buffer.currentAbsoluteRow()}",
            buffer.currentAbsoluteRow() >= 3600
        )
    }

    @Test
    fun testDecscAndDecrcSaveAndRestoreSgrCharsetsOriginModeAndPendingWrap() {
        val buffer = TerminalBuffer(cols = 10, rows = 5)
        val parser = AnsiParser(buffer)

        // Configure SGR bold + red fg, G0 = DEC Special Graphics ('0'), DECOM = on, and move cursor to right margin with pendingWrap
        parser.processString("\u001b[2;4r\u001b[?6h\u001b(0\u001b[1;31m\u001b[1;10Hq")
        assertTrue(buffer.originMode)
        assertEquals('0', buffer.g0Charset)
        assertTrue(buffer.pendingWrap)
        val initialCell = buffer.getCell(1, 9)
        assertEquals('─', initialCell.char)
        assertTrue(initialCell.isBold)
        assertNotNull(initialCell.fgColor)

        // Save cursor via ESC 7 (DECSC)
        parser.processString("\u001b7")

        // Mutate state: reset SGR, G0 = ASCII, DECOM = off, move cursor to (0, 0)
        parser.processString("\u001b[?6l\u001b(B\u001b[0m\u001b[1;1H")
        assertFalse(buffer.originMode)
        assertEquals('B', buffer.g0Charset)
        assertFalse(buffer.pendingWrap)
        assertEquals(0, buffer.cursorRow)
        assertEquals(0, buffer.cursorCol)

        // Restore cursor via ESC 8 (DECRC)
        parser.processString("\u001b8")
        assertTrue(buffer.originMode)
        assertEquals('0', buffer.g0Charset)
        assertTrue(buffer.pendingWrap)
        assertEquals(1, buffer.cursorRow)
        assertEquals(9, buffer.cursorCol)

        // Writing 'q' after restore should wrap to row 2, col 0 with DEC Special Graphics ('─'), bold, and same fgColor
        parser.processString("q")
        val restoredCell = buffer.getCell(2, 0)
        assertEquals('─', restoredCell.char)
        assertTrue(restoredCell.isBold)
        assertEquals(initialCell.fgColor, restoredCell.fgColor)
    }
}

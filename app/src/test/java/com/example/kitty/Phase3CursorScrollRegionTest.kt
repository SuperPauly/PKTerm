package com.example.kitty

import org.junit.Assert.assertEquals
import org.junit.Test

class Phase3CursorScrollRegionTest {

    private fun rowText(buffer: TerminalBuffer, row: Int): String {
        val sb = StringBuilder()
        val primitiveRow = buffer.getVisiblePrimitiveRow(row)
        for (c in 0 until buffer.cols) {
            sb.append(primitiveRow.chars[c])
        }
        return sb.toString().trimEnd()
    }

    @Test
    fun lfVtFfAndIndPreserveCursorColumnWhileCrAndNelResetToZero() {
        val buffer = TerminalBuffer(cols = 20, rows = 8)
        val parser = AnsiParser(buffer)

        // Writing "abc\ndef" without \r places 'd' at col 3 on row 1
        parser.processString("abc\ndef")
        assertEquals("abc", rowText(buffer, 0))
        assertEquals("   def", rowText(buffer, 1))
        assertEquals(1, buffer.cursorRow)
        assertEquals(6, buffer.cursorCol)

        // VT (\u000b), FF (\u000c), and ESC D (IND) also preserve cursor column
        parser.processString("\u000bX\u000cY\u001bDZ")
        assertEquals(4, buffer.cursorRow)
        assertEquals(9, buffer.cursorCol)
        assertEquals('X', buffer.getVisiblePrimitiveRow(2).chars[6])
        assertEquals('Y', buffer.getVisiblePrimitiveRow(3).chars[7])
        assertEquals('Z', buffer.getVisiblePrimitiveRow(4).chars[8])

        // ESC E (NEL) resets cursorCol to 0 and moves down one line
        parser.processString("\u001bESTART")
        assertEquals(5, buffer.cursorRow)
        assertEquals(5, buffer.cursorCol)
        assertEquals("START", rowText(buffer, 5))

        // Enabling LNM (ANSI mode 20: CSI 20 h) causes LF to reset cursorCol = 0
        parser.processString("\u001b[20h\nLINE6")
        assertEquals(6, buffer.cursorRow)
        assertEquals("LINE6", rowText(buffer, 6))

        // Even with LNM enabled, ESC D (IND) strictly preserves cursorCol
        parser.processString("\u001bDAFTER")
        assertEquals(7, buffer.cursorRow)
        assertEquals("     AFTER", rowText(buffer, 7))
    }

    @Test
    fun ilDlSuSdRespectDecstbmScrollRegionAndIgnoreOutOfRegionIlDl() {
        val buffer = TerminalBuffer(cols = 20, rows = 8)
        val parser = AnsiParser(buffer)

        // Populate rows 0..7 with "ROW0".."ROW7"
        for (r in 0 until 8) {
            parser.processString("\u001b[${r + 1};1HROW$r")
        }

        // Set DECSTBM scroll region to 1-based rows 2..5 (0-based rows 1..4)
        parser.processString("\u001b[2;5r")

        // 1. SU (CSI S): scrolls rows 1..4 up by 1; row 0 and rows 5..7 stay untouched
        parser.processString("\u001b[S")
        assertEquals("ROW0", rowText(buffer, 0))
        assertEquals("ROW2", rowText(buffer, 1))
        assertEquals("ROW3", rowText(buffer, 2))
        assertEquals("ROW4", rowText(buffer, 3))
        assertEquals("", rowText(buffer, 4))
        assertEquals("ROW5", rowText(buffer, 5))
        assertEquals("ROW6", rowText(buffer, 6))
        assertEquals("ROW7", rowText(buffer, 7))

        // 2. SD (CSI T): scrolls rows 1..4 down by 1; row 0 and rows 5..7 stay untouched
        parser.processString("\u001b[T")
        assertEquals("ROW0", rowText(buffer, 0))
        assertEquals("", rowText(buffer, 1))
        assertEquals("ROW2", rowText(buffer, 2))
        assertEquals("ROW3", rowText(buffer, 3))
        assertEquals("ROW4", rowText(buffer, 4))
        assertEquals("ROW5", rowText(buffer, 5))
        assertEquals("ROW6", rowText(buffer, 6))
        assertEquals("ROW7", rowText(buffer, 7))

        // Restore ROW1 at 0-based row 1 (1-based row 2)
        parser.processString("\u001b[2;1HROW1")

        // 3. IL (CSI L) at 0-based row 2 (1-based row 3): inserts blank line at row 2,
        // shifts row 2->3, row 3->4 (evicting ROW4), leaving row 0, row 1, and rows 5..7 intact
        parser.processString("\u001b[3;1H\u001b[L")
        assertEquals("ROW0", rowText(buffer, 0))
        assertEquals("ROW1", rowText(buffer, 1))
        assertEquals("", rowText(buffer, 2))
        assertEquals("ROW2", rowText(buffer, 3))
        assertEquals("ROW3", rowText(buffer, 4))
        assertEquals("ROW5", rowText(buffer, 5))
        assertEquals("ROW6", rowText(buffer, 6))
        assertEquals("ROW7", rowText(buffer, 7))

        // 4. DL (CSI M) at 0-based row 2 (1-based row 3): deletes blank line at row 2,
        // shifts row 3->2, row 4->3, clears row 4, leaving row 0, row 1, and rows 5..7 intact
        parser.processString("\u001b[3;1H\u001b[M")
        assertEquals("ROW0", rowText(buffer, 0))
        assertEquals("ROW1", rowText(buffer, 1))
        assertEquals("ROW2", rowText(buffer, 2))
        assertEquals("ROW3", rowText(buffer, 3))
        assertEquals("", rowText(buffer, 4))
        assertEquals("ROW5", rowText(buffer, 5))
        assertEquals("ROW6", rowText(buffer, 6))
        assertEquals("ROW7", rowText(buffer, 7))

        // 5. IL and DL outside the scroll region (row 0 or row 6) must be ignored
        parser.processString("\u001b[1;1H\u001b[L\u001b[M")
        parser.processString("\u001b[7;1H\u001b[L\u001b[M")
        assertEquals("ROW0", rowText(buffer, 0))
        assertEquals("ROW1", rowText(buffer, 1))
        assertEquals("ROW2", rowText(buffer, 2))
        assertEquals("ROW3", rowText(buffer, 3))
        assertEquals("", rowText(buffer, 4))
        assertEquals("ROW5", rowText(buffer, 5))
        assertEquals("ROW6", rowText(buffer, 6))
        assertEquals("ROW7", rowText(buffer, 7))
    }
}

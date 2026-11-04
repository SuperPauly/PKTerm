package com.example.kitty

import com.example.theme.RainglowThemes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2CsiTest {

    @Test
    fun `private CSI greater-than sequence modifyOtherKeys does not enable SGR underline or dim`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        val responses = mutableListOf<String>()
        val parser = AnsiParser(
            buffer = buffer,
            theme = RainglowThemes.Aztec,
            onResponseNeeded = { bytes -> responses.add(String(bytes, Charsets.UTF_8)) }
        )

        // Enable bold first, then send CSI > 4;2 m (xterm modifyOtherKeys mode 2), then write 'A'
        parser.processString("\u001b[1m\u001b[>4;2mA")

        val row0 = buffer.getVisiblePrimitiveRow(0)
        assertEquals('A', row0.chars[0])
        val flags = row0.styleFlags[0]
        assertTrue(
            "Bold should remain enabled (SGR 2 in >4;2m must not clear bold)",
            (flags and TerminalBuffer.STYLE_BOLD) != 0
        )
        assertFalse("CSI > 4;2 m must not enable SGR 4 underline", (flags and TerminalBuffer.STYLE_UNDERLINE) != 0)
        assertEquals(2, buffer.modifyOtherKeysMode)

        // Query modifyOtherKeys via CSI ? 4 m
        parser.processString("\u001b[?4m")
        assertEquals("\u001b[>4;2m", responses.last())
        buffer.close()
    }

    @Test
    fun `DECRQM and DECSTR intermediate bytes do not leak characters and emit valid replies`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        val responses = mutableListOf<String>()
        val parser = AnsiParser(
            buffer = buffer,
            theme = RainglowThemes.Aztec,
            onResponseNeeded = { bytes -> responses.add(String(bytes, Charsets.UTF_8)) }
        )

        // 1. Query DEC private mode 2026 before and after enabling
        parser.processString("\u001b[?2026\$p")
        assertEquals("\u001b[?2026;2\$y", responses.last())

        parser.processString("\u001b[?2026h\u001b[?2026\$p")
        assertEquals("\u001b[?2026;1\$y", responses.last())

        // 2. Query ANSI standard mode 4 (IRM) before and after enabling
        parser.processString("\u001b[4\$p")
        assertEquals("\u001b[4;2\$y", responses.last())
        parser.processString("\u001b[4h\u001b[4\$p")
        assertEquals("\u001b[4;1\$y", responses.last())

        // 3. Query unknown mode returns Pm = 0
        parser.processString("\u001b[?9999\$p")
        assertEquals("\u001b[?9999;0\$y", responses.last())

        // 4. Verify no literal 'p' leaked onto the terminal grid
        val row0Text = String(buffer.getVisiblePrimitiveRow(0).chars).trim()
        assertEquals("Intermediate '$' sequences must not leak 'p' onto the grid", "", row0Text)

        // 5. Verify DECSTR (`CSI ! p`) resets modes & SGR without clearing screen text or OSC 7501 tasks
        parser.processString("Hello")
        parser.processString("\u001b]7501;state=working:id=agent1:title=QnVpbGRpbmc=\u0007")
        parser.processString("\u001b[1;4m\u001b[?1h\u001b[?6h\u001b[?7l\u001b[?25l\u001b[5;10r")
        assertTrue(buffer.applicationCursorKeysMode)
        assertTrue(buffer.originMode)
        assertFalse(buffer.autoWrapMode)
        assertFalse(buffer.isCursorVisible)

        // Execute DECSTR (`CSI ! p`) and DECSCA (`CSI 2 " q`)
        parser.processString("\u001b[!p\u001b[2\"q")

        assertFalse(buffer.applicationCursorKeysMode)
        assertFalse(buffer.originMode)
        assertTrue(buffer.autoWrapMode)
        assertTrue(buffer.isCursorVisible)
        assertFalse(buffer.insertMode)
        assertEquals(0, buffer.cursorRow)
        assertEquals(0, buffer.cursorCol)
        assertEquals(
            "Screen text must survive DECSTR soft reset",
            "Hello",
            String(buffer.getVisiblePrimitiveRow(0).chars, 0, 5)
        )
        assertTrue(
            "OSC 7501 tasks must survive DECSTR soft reset",
            buffer.oscState.snapshot.value.tasks7501.containsKey("agent1")
        )
        buffer.close()
    }

    @Test
    fun `XTWINOPS CSI 14 16 18 t and OSC 1337 ReportCellSize report dynamic cell and pixel metrics`() {
        val buffer = TerminalBuffer(cols = 110, rows = 42)
        buffer.updateCellMetrics(cellWidthPx = 14.5f, cellHeightPx = 29.0f, pixelWidth = 1595, pixelHeight = 1218)

        val responses = mutableListOf<String>()
        val parser = AnsiParser(
            buffer = buffer,
            theme = RainglowThemes.Aztec,
            onResponseNeeded = { bytes -> responses.add(String(bytes, Charsets.UTF_8)) }
        )

        parser.processString("\u001b[14t")
        assertEquals("\u001b[4;1218;1595t", responses.last())

        parser.processString("\u001b[16t")
        assertEquals("\u001b[6;29;14t", responses.last())

        parser.processString("\u001b[18t")
        assertEquals("\u001b[8;42;110t", responses.last())

        parser.processString("\u001b]1337;ReportCellSize\u0007")
        assertEquals("\u001b]1337;ReportCellSize=29.0;14.5\u001b\\", responses.last())
        buffer.close()
    }

    @Test
    fun `20-digit CSI parameter clamps cleanly to 65535 without integer overflow`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        val parser = AnsiParser(buffer = buffer, theme = RainglowThemes.Aztec)

        parser.processString("\u001b[99999999999999999999;12345678901234567890;42H")
        val parsed = parser.getLastParsedCsiParams()
        assertArrayEquals(intArrayOf(65535, 65535, 42), parsed)
        assertEquals(23, buffer.cursorRow)
        assertEquals(79, buffer.cursorCol)
        buffer.close()
    }
}

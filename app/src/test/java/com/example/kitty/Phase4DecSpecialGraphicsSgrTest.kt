package com.example.kitty

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4DecSpecialGraphicsSgrTest {

    @Test
    fun decSpecialGraphicsG0G1AndSoSiTranslateBoxDrawingGlyphs() {
        val buffer = TerminalBuffer(cols = 20, rows = 4)
        val parser = AnsiParser(buffer)

        // ESC(0 activates DEC Special Graphics in G0; lqk -> ┌─┐; ESC(B restores US-ASCII in G0
        parser.processString("\u001b(0lqk\u001b(Blqk")
        assertEquals('┌', buffer.getCell(0, 0).char)
        assertEquals('─', buffer.getCell(0, 1).char)
        assertEquals('┐', buffer.getCell(0, 2).char)
        assertEquals('l', buffer.getCell(0, 3).char)
        assertEquals('q', buffer.getCell(0, 4).char)
        assertEquals('k', buffer.getCell(0, 5).char)

        // ESC)0 sets G1 to DEC Special Graphics; SO (0x0E) shifts to G1; SI (0x0F) shifts back to G0
        parser.processString("\r\n\u001b)0\u000emjqxn`\u000fmjq")
        assertEquals('└', buffer.getCell(1, 0).char)
        assertEquals('┘', buffer.getCell(1, 1).char)
        assertEquals('─', buffer.getCell(1, 2).char)
        assertEquals('│', buffer.getCell(1, 3).char)
        assertEquals('┼', buffer.getCell(1, 4).char)
        assertEquals('◆', buffer.getCell(1, 5).char)
        assertEquals('m', buffer.getCell(1, 6).char)
        assertEquals('j', buffer.getCell(1, 7).char)
        assertEquals('q', buffer.getCell(1, 8).char)
    }

    @Test
    fun sgrDimBoldUnderlineStylesOverlineConcealAndColonRgbSubparameters() {
        val buffer = TerminalBuffer(cols = 30, rows = 4)
        val parser = AnsiParser(buffer)

        // 1. ESC[1;2m enables both bold and dim; ESC[22m clears both
        parser.processString("\u001b[1;2mA\u001b[22mB")
        val cellA = buffer.getCell(0, 0)
        assertTrue(cellA.isBold)
        assertTrue(cellA.isDim)

        val cellB = buffer.getCell(0, 1)
        assertFalse(cellB.isBold)
        assertFalse(cellB.isDim)

        // 2. ITU T.416 colon-separated RGB (with empty colorspace `::`, explicit colorspace `:0:`, and 5-element `:`)
        // plus underline color 58:2::r:g:b and curly/dotted/double/overline/conceal attributes
        parser.processString(
            "\u001b[38:2::255:128:0;48:2:0:10:20:30;58:2:100:200:50;4:3;53;8mC" +
                "\u001b[21;28;55;59mD" +
                "\u001b[4:4mE" +
                "\u001b[4:0mF"
        )

        val cellC = buffer.getCell(0, 2)
        assertEquals(Color(255, 128, 0), cellC.fgColor)
        assertEquals(Color(10, 20, 30), cellC.bgColor)
        assertEquals(Color(100, 200, 50), cellC.underlineColor)
        assertTrue(cellC.isUndercurl)
        assertFalse(cellC.isUnderline)
        assertTrue(cellC.isOverline)
        assertTrue(cellC.isConcealed)

        val cellD = buffer.getCell(0, 3)
        assertTrue(cellD.isDoubleUnderline)
        assertFalse(cellD.isUndercurl)
        assertFalse(cellD.isConcealed)
        assertFalse(cellD.isOverline)
        assertNull(cellD.underlineColor)

        val cellE = buffer.getCell(0, 4)
        assertTrue(cellE.isDottedUnderline)
        assertFalse(cellE.isDoubleUnderline)

        val cellF = buffer.getCell(0, 5)
        assertFalse(cellF.isUnderline)
        assertFalse(cellF.isDoubleUnderline)
        assertFalse(cellF.isUndercurl)
        assertFalse(cellF.isDottedUnderline)
        // Colors set earlier remain active because 4:0 only clears underline, not SGR 0
        assertEquals(Color(255, 128, 0), cellF.fgColor)
    }
}

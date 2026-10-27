package com.example.kitty

import com.example.data.ssh.TerminalStdinFlow
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5UnicodeWcwidthGraphemeTest {

    @Test
    fun encodeTextWithModifiersAndCrEncodesSurrogatePairEmojiAsFourUtf8Bytes() {
        val encoded = TerminalStdinFlow.encodeTextWithModifiersAndCr("😀")
        assertArrayEquals(
            byteArrayOf(0xF0.toByte(), 0x9F.toByte(), 0x98.toByte(), 0x80.toByte()),
            encoded
        )

        // Verify mixed ASCII + emoji + newline normalization
        val mixed = TerminalStdinFlow.encodeTextWithModifiersAndCr("hi🚀\n")
        assertArrayEquals(
            byteArrayOf(
                'h'.code.toByte(),
                'i'.code.toByte(),
                0xF0.toByte(),
                0x9F.toByte(),
                0x9A.toByte(),
                0x80.toByte(),
                '\r'.code.toByte()
            ),
            mixed
        )
    }

    @Test
    fun wideCjkAndEmojiAdvanceByTwoWithSpacerAndCombiningMarksAttachToPreviousCell() {
        val buffer = TerminalBuffer(cols = 10, rows = 4)
        val parser = AnsiParser(buffer)

        // 1. Writing "中a" places "中" at col 0 (width 2), spacer at col 1, and 'a' at col 2
        parser.processString("中a")
        assertEquals(3, buffer.cursorCol)

        val cell0 = buffer.getCell(0, 0)
        assertEquals('中', cell0.char)
        assertEquals("中", cell0.grapheme)
        assertEquals(2, cell0.width)
        assertFalse(cell0.isWideSpacer)

        val cell1 = buffer.getCell(0, 1)
        assertEquals(0, cell1.width)
        assertTrue(cell1.isWideSpacer)
        assertEquals("", cell1.grapheme)

        val cell2 = buffer.getCell(0, 2)
        assertEquals('a', cell2.char)
        assertEquals("a", cell2.grapheme)
        assertEquals(1, cell2.width)
        assertFalse(cell2.isWideSpacer)

        // 2. Combining accent (U+0301 COMBINING ACUTE ACCENT) attaches to 'a' at col 2 without advancing cursorCol
        parser.processString("\u0301b")
        assertEquals(4, buffer.cursorCol)
        assertEquals("a\u0301", buffer.getCell(0, 2).grapheme)
        assertEquals('b', buffer.getCell(0, 3).char)

        // 3. Surrogate-pair emoji (😀 U+1F600) occupies 2 columns (col 4 and spacer at col 5)
        parser.processString("😀c")
        assertEquals(7, buffer.cursorCol)
        val emojiCell = buffer.getCell(0, 4)
        assertEquals("😀", emojiCell.grapheme)
        assertEquals(2, emojiCell.width)
        assertTrue(buffer.getCell(0, 5).isWideSpacer)
        assertEquals('c', buffer.getCell(0, 6).char)

        // 4. Overwriting the right half (spacer at col 1) of "中" with 'X' clears the orphaned left half at col 0
        parser.processString("\u001b[1;2HX")
        assertEquals(' ', buffer.getCell(0, 0).char)
        assertEquals(1, buffer.getCell(0, 0).width)
        assertEquals('X', buffer.getCell(0, 1).char)
        assertFalse(buffer.getCell(0, 1).isWideSpacer)
    }
}

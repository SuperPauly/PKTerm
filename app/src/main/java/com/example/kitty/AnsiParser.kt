package com.example.kitty

import androidx.compose.ui.graphics.Color
import com.example.theme.RainglowTheme
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

class AnsiParser(
    private val buffer: TerminalBuffer,
    var theme: RainglowTheme,
    private val onTitleChanged: ((String) -> Unit)? = null,
    private val onCwdChanged: ((String) -> Unit)? = null,
    private val onBell: (() -> Unit)? = null,
    private val onResponseNeeded: ((ByteArray) -> Unit)? = null
) {
    private enum class State {
        NORMAL,
        ESC,
        ESC_CHARSET,
        CSI,
        OSC,
        KITTY_GRAPHICS,
        STRING_TERMINATOR
    }

    private var state = State.NORMAL
    private val paramBuffer = StringBuilder(64)
    private val oscBuffer = StringBuilder(256)
    private val kittyBuffer = StringBuilder(1024)

    // Pre-allocated integer parameter array for zero-allocation CSI/SGR parsing
    private val csiParams = IntArray(32)
    private var csiParamCount = 0

    // Incremental UTF-8 decoder to avoid String allocations and handle split multi-byte characters across packets
    private val utf8Decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    private val leftoverBytes = ByteBuffer.allocate(64)
    private var decodeCharBuffer = CharBuffer.allocate(32768)

    // Pre-computed 256-color palette cache for zero-allocation SGR 38;5;n / 48;5;n lookups
    private val color256Cache = Array(256) { index ->
        when (index) {
            in 16..231 -> {
                val n = index - 16
                val b = (n % 6) * 51
                val g = ((n / 6) % 6) * 51
                val r = (n / 36) * 51
                Color(r, g, b)
            }
            in 232..255 -> {
                val gray = (index - 232) * 10 + 8
                Color(gray, gray, gray)
            }
            else -> Color.Unspecified
        }
    }

    // Active text formatting state
    private var currentFg: Color? = null
    private var currentBg: Color? = null
    private var isBold = false
    private var isItalic = false
    private var isUnderline = false
    private var isUndercurl = false
    private var isStrikethrough = false
    private var isInverse = false
    private var isBlink = false

    // Pre-packed primitive style state updated on SGR changes for zero-overhead character writes
    private var cachedFgArgb: Int = 0
    private var cachedBgArgb: Int = 0
    private var cachedStyleFlags: Int = 0

    private fun refreshCachedPrimitiveStyle() {
        val fg = currentFg
        val bg = currentBg
        cachedFgArgb = fg?.let {
            val a = (it.alpha * 255.0f + 0.5f).toInt().coerceIn(0, 255)
            val r = (it.red * 255.0f + 0.5f).toInt().coerceIn(0, 255)
            val g = (it.green * 255.0f + 0.5f).toInt().coerceIn(0, 255)
            val b = (it.blue * 255.0f + 0.5f).toInt().coerceIn(0, 255)
            (a shl 24) or (r shl 16) or (g shl 8) or b
        } ?: 0
        cachedBgArgb = bg?.let {
            val a = (it.alpha * 255.0f + 0.5f).toInt().coerceIn(0, 255)
            val r = (it.red * 255.0f + 0.5f).toInt().coerceIn(0, 255)
            val g = (it.green * 255.0f + 0.5f).toInt().coerceIn(0, 255)
            val b = (it.blue * 255.0f + 0.5f).toInt().coerceIn(0, 255)
            (a shl 24) or (r shl 16) or (g shl 8) or b
        } ?: 0
        cachedStyleFlags = TerminalBuffer.packStyleFlags(
            bold = isBold,
            italic = isItalic,
            underline = isUnderline,
            undercurl = isUndercurl,
            strikethrough = isStrikethrough,
            inverse = isInverse,
            blink = isBlink,
            hasFg = fg != null,
            hasBg = bg != null
        )
    }

    /**
     * Decodes incoming UTF-8 bytes incrementally (preserving split multi-byte codepoints across TCP reads)
     * and processes the entire chunk under a single buffer lock, emitting a single frame version bump.
     */
    @Synchronized
    fun processBytes(data: ByteArray, length: Int) {
        if (length <= 0) return

        val totalBytes = leftoverBytes.position() + length
        val inputBuffer = if (leftoverBytes.position() > 0) {
            val combined = ByteBuffer.allocate(totalBytes)
            leftoverBytes.flip()
            combined.put(leftoverBytes)
            leftoverBytes.clear()
            combined.put(data, 0, length)
            combined.flip()
            combined
        } else {
            ByteBuffer.wrap(data, 0, length)
        }

        if (decodeCharBuffer.capacity() < totalBytes) {
            decodeCharBuffer = CharBuffer.allocate((totalBytes * 2).coerceAtLeast(32768))
        }
        decodeCharBuffer.clear()

        utf8Decoder.decode(inputBuffer, decodeCharBuffer, false)

        if (inputBuffer.hasRemaining()) {
            leftoverBytes.clear()
            while (inputBuffer.hasRemaining() && leftoverBytes.hasRemaining()) {
                leftoverBytes.put(inputBuffer.get())
            }
        }

        decodeCharBuffer.flip()
        val charCount = decodeCharBuffer.remaining()
        if (charCount > 0) {
            val chars = decodeCharBuffer.array()
            val offset = decodeCharBuffer.arrayOffset() + decodeCharBuffer.position()
            processCharArray(chars, offset, charCount)
        }
    }

    @Synchronized
    fun processString(text: String) {
        if (text.isEmpty()) return
        synchronized(buffer) {
            for (i in 0 until text.length) {
                processSingleChar(text[i])
            }
            buffer.notifyVersionChanged()
        }
    }

    private fun processCharArray(chars: CharArray, offset: Int, count: Int) {
        synchronized(buffer) {
            val end = offset + count
            for (i in offset until end) {
                processSingleChar(chars[i])
            }
            buffer.notifyVersionChanged()
        }
    }

    private fun processSingleChar(c: Char) {
        when (state) {
            State.NORMAL -> handleNormal(c)
            State.ESC -> handleEsc(c)
            State.ESC_CHARSET -> {
                state = State.NORMAL
            }
            State.CSI -> handleCsi(c)
            State.OSC -> handleOsc(c)
            State.KITTY_GRAPHICS -> handleKittyGraphics(c)
            State.STRING_TERMINATOR -> {
                state = State.NORMAL
            }
        }
    }

    private fun handleNormal(c: Char) {
        when (c) {
            '\u001b' -> {
                state = State.ESC
            }
            '\u0007' -> {
                onBell?.invoke()
            }
            else -> {
                buffer.writeCharPrimitive(
                    c = c,
                    fgArgbColor = cachedFgArgb,
                    bgArgbColor = cachedBgArgb,
                    packedStyleFlags = cachedStyleFlags
                )
            }
        }
    }

    private fun handleEsc(c: Char) {
        when (c) {
            '[' -> {
                paramBuffer.setLength(0)
                state = State.CSI
            }
            ']' -> {
                oscBuffer.setLength(0)
                state = State.OSC
            }
            '_' -> {
                kittyBuffer.setLength(0)
                state = State.KITTY_GRAPHICS
            }
            '(', ')', '*', '+' -> {
                state = State.ESC_CHARSET
            }
            '7' -> {
                buffer.saveCursor()
                state = State.NORMAL
            }
            '8' -> {
                buffer.restoreCursor()
                state = State.NORMAL
            }
            'D' -> {
                buffer.newLine()
                state = State.NORMAL
            }
            'E' -> {
                buffer.cursorCol = 0
                buffer.newLine()
                state = State.NORMAL
            }
            'M' -> {
                buffer.reverseIndex()
                state = State.NORMAL
            }
            'c' -> {
                resetSgr()
                buffer.eraseScreen(2)
                buffer.cursorRow = 0
                buffer.cursorCol = 0
                state = State.NORMAL
            }
            '=', '>', '\\' -> {
                state = State.NORMAL
            }
            else -> {
                state = State.NORMAL
            }
        }
    }

    private fun handleCsi(c: Char) {
        if ((c in '0'..'9') || c == ';' || c == '?' || c == ':' || c == '>' || c == '<' || c == '=' || c == ' ') {
            paramBuffer.append(c)
        } else {
            executeCsi(c)
            paramBuffer.setLength(0)
            state = State.NORMAL
        }
    }

    /**
     * Zero-allocation parser that extracts semicolon/colon separated integer parameters from [paramBuffer]
     * starting at [startIndex] into [csiParams].
     */
    private fun parseCsiParams(startIndex: Int, endIndex: Int = paramBuffer.length) {
        csiParamCount = 0
        if (startIndex >= endIndex) return

        var currentVal = -1
        for (i in startIndex until endIndex) {
            val ch = paramBuffer[i]
            when {
                ch in '0'..'9' -> {
                    currentVal = if (currentVal < 0) (ch - '0') else (currentVal * 10 + (ch - '0'))
                }
                ch == ';' || ch == ':' -> {
                    if (csiParamCount < csiParams.size) {
                        csiParams[csiParamCount++] = if (currentVal < 0) 0 else currentVal
                    }
                    currentVal = -1
                }
            }
        }
        if (csiParamCount < csiParams.size) {
            csiParams[csiParamCount++] = if (currentVal < 0) 0 else currentVal
        }
    }

    private fun getParamOrDefault(index: Int, defaultVal: Int): Int {
        if (index >= csiParamCount) return defaultVal
        val v = csiParams[index]
        return if (v <= 0) defaultVal else v
    }

    private fun executeCsi(cmd: Char) {
        val len = paramBuffer.length
        val firstChar = if (len > 0) paramBuffer[0] else '\u0000'
        val isPrivate = firstChar == '?'
        val startIdx = if (isPrivate) 1 else 0
        val effectiveEnd = if (len > 0 && paramBuffer[len - 1] == ' ') len - 1 else len

        when (cmd) {
            'm' -> handleSgr(startIdx, effectiveEnd)
            'H', 'f' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val row = getParamOrDefault(0, 1) - 1
                val col = getParamOrDefault(1, 1) - 1
                buffer.cursorRow = row.coerceIn(0, buffer.rows - 1)
                buffer.cursorCol = col.coerceIn(0, buffer.cols - 1)
                val dirty = buffer.dirtyRows
                if (buffer.cursorRow in dirty.indices) dirty[buffer.cursorRow] = true
            }
            'A' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.cursorRow = (buffer.cursorRow - n).coerceAtLeast(0)
            }
            'B' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.cursorRow = (buffer.cursorRow + n).coerceAtMost(buffer.rows - 1)
            }
            'C' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.cursorCol = (buffer.cursorCol + n).coerceAtMost(buffer.cols - 1)
            }
            'D' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.cursorCol = (buffer.cursorCol - n).coerceAtLeast(0)
            }
            'E' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.cursorRow = (buffer.cursorRow + n).coerceAtMost(buffer.rows - 1)
                buffer.cursorCol = 0
            }
            'F' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.cursorRow = (buffer.cursorRow - n).coerceAtLeast(0)
                buffer.cursorCol = 0
            }
            'G', '`' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val col = getParamOrDefault(0, 1) - 1
                buffer.cursorCol = col.coerceIn(0, buffer.cols - 1)
            }
            'd' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val row = getParamOrDefault(0, 1) - 1
                buffer.cursorRow = row.coerceIn(0, buffer.rows - 1)
            }
            'J' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val mode = if (csiParamCount > 0) csiParams[0] else 0
                buffer.eraseScreen(mode)
            }
            'K' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val mode = if (csiParamCount > 0) csiParams[0] else 0
                buffer.eraseLine(mode)
            }
            '@' -> {
                parseCsiParams(startIdx, effectiveEnd)
                buffer.insertBlankChars(getParamOrDefault(0, 1))
            }
            'P' -> {
                parseCsiParams(startIdx, effectiveEnd)
                buffer.deleteChars(getParamOrDefault(0, 1))
            }
            'X' -> {
                parseCsiParams(startIdx, effectiveEnd)
                buffer.eraseChars(getParamOrDefault(0, 1))
            }
            'L' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val count = getParamOrDefault(0, 1)
                repeat(count) {
                    buffer.scrollDownRegion(buffer.cursorRow, buffer.rows - 1)
                }
            }
            'M' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val count = getParamOrDefault(0, 1)
                repeat(count) {
                    buffer.scrollUpRegion(buffer.cursorRow, buffer.rows - 1)
                }
            }
            'S' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val count = getParamOrDefault(0, 1)
                repeat(count) { buffer.scrollUp() }
            }
            'T' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val count = getParamOrDefault(0, 1)
                repeat(count) { buffer.scrollDownRegion(0, buffer.rows - 1) }
            }
            'r' -> {
                if (!isPrivate) {
                    parseCsiParams(startIdx, effectiveEnd)
                    val top = getParamOrDefault(0, 1)
                    val bottom = if (csiParamCount >= 2 && csiParams[1] > 0) csiParams[1] else buffer.rows
                    buffer.setScrollRegion(top, bottom)
                }
            }
            's' -> buffer.saveCursor()
            'u' -> {
                // Kitty keyboard protocol progressive enhancement or restore cursor
                when (firstChar) {
                    '>' -> {
                        parseCsiParams(1, effectiveEnd)
                        val flags = if (csiParamCount > 0) csiParams[0] else 0
                        buffer.keyboardState.pushFlags(flags)
                    }
                    '<' -> {
                        parseCsiParams(1, effectiveEnd)
                        val count = getParamOrDefault(0, 1)
                        buffer.keyboardState.popFlags(count)
                    }
                    '=' -> {
                        parseCsiParams(1, effectiveEnd)
                        val flags = if (csiParamCount > 0) csiParams[0] else 0
                        val mode = getParamOrDefault(1, 1)
                        buffer.keyboardState.setFlags(flags, mode)
                    }
                    '?' -> {
                        val response = "\u001b[?${buffer.keyboardState.currentFlags}u"
                        onResponseNeeded?.invoke(response.toByteArray(Charsets.UTF_8))
                    }
                    else -> {
                        buffer.restoreCursor()
                    }
                }
            }
            'h' -> {
                if (isPrivate) {
                    parseCsiParams(startIdx, effectiveEnd)
                    for (i in 0 until csiParamCount) {
                        when (csiParams[i]) {
                            25 -> buffer.isCursorVisible = true
                            47, 1047, 1049 -> buffer.setAlternateBuffer(true)
                        }
                    }
                }
            }
            'l' -> {
                if (isPrivate) {
                    parseCsiParams(startIdx, effectiveEnd)
                    for (i in 0 until csiParamCount) {
                        when (csiParams[i]) {
                            25 -> buffer.isCursorVisible = false
                            47, 1047, 1049 -> buffer.setAlternateBuffer(false)
                        }
                    }
                }
            }
            'n' -> {
                parseCsiParams(startIdx, effectiveEnd)
                if (!isPrivate && csiParamCount > 0) {
                    when (csiParams[0]) {
                        5 -> onResponseNeeded?.invoke("\u001b[0n".toByteArray(Charsets.UTF_8))
                        6 -> {
                            val r = buffer.cursorRow + 1
                            val c = buffer.cursorCol + 1
                            onResponseNeeded?.invoke("\u001b[$r;${c}R".toByteArray(Charsets.UTF_8))
                        }
                    }
                }
            }
            'c' -> {
                if (firstChar == '>' || firstChar == '\u0000' || !isPrivate) {
                    onResponseNeeded?.invoke("\u001b[?62;c".toByteArray(Charsets.UTF_8))
                }
            }
            'q' -> {
                parseCsiParams(startIdx, effectiveEnd)
                val style = if (csiParamCount > 0) csiParams[0] else 2
                buffer.cursorStyle = when (style) {
                    0, 1, 2 -> CursorStyle.BLOCK
                    3, 4 -> CursorStyle.UNDERLINE
                    5, 6 -> CursorStyle.BAR
                    else -> CursorStyle.BLOCK
                }
            }
        }
    }

    private fun handleSgr(startIndex: Int, endIndex: Int) {
        if (startIndex >= endIndex) {
            resetSgr()
            return
        }

        // Check for Kitty undercurl sub-parameter "4:3" before parsing integer tokens
        var hasUndercurl = false
        for (i in startIndex until endIndex - 2) {
            if (paramBuffer[i] == '4' && paramBuffer[i + 1] == ':' && paramBuffer[i + 2] == '3') {
                hasUndercurl = true
                break
            }
        }

        parseCsiParams(startIndex, endIndex)
        if (csiParamCount == 0) {
            resetSgr()
            return
        }

        var idx = 0
        while (idx < csiParamCount) {
            val code = csiParams[idx]
            when (code) {
                0 -> resetSgr()
                1 -> isBold = true
                2 -> isBold = false
                3 -> isItalic = true
                4 -> {
                    if (hasUndercurl && idx + 1 < csiParamCount && csiParams[idx + 1] == 3) {
                        isUndercurl = true
                        idx++
                    } else {
                        isUnderline = true
                    }
                }
                5 -> isBlink = true
                7 -> isInverse = true
                9 -> isStrikethrough = true
                22 -> isBold = false
                23 -> isItalic = false
                24 -> {
                    isUnderline = false
                    isUndercurl = false
                }
                25 -> isBlink = false
                27 -> isInverse = false
                29 -> isStrikethrough = false

                in 30..37 -> currentFg = theme.getAnsiColor(code - 30)
                39 -> currentFg = null
                in 40..47 -> currentBg = theme.getAnsiColor(code - 40)
                49 -> currentBg = null
                in 90..97 -> currentFg = theme.getAnsiColor(code - 90 + 8)
                in 100..107 -> currentBg = theme.getAnsiColor(code - 100 + 8)

                38 -> {
                    // Extended foreground: 38;5;n (256 color) or 38;2;r;g;b (24-bit TrueColor)
                    if (idx + 1 < csiParamCount && csiParams[idx + 1] == 5) {
                        if (idx + 2 < csiParamCount) {
                            val colorIdx = csiParams[idx + 2]
                            currentFg = decode256Color(colorIdx)
                            idx += 2
                        }
                    } else if (idx + 1 < csiParamCount && csiParams[idx + 1] == 2) {
                        if (idx + 4 < csiParamCount) {
                            val r = csiParams[idx + 2].coerceIn(0, 255)
                            val g = csiParams[idx + 3].coerceIn(0, 255)
                            val b = csiParams[idx + 4].coerceIn(0, 255)
                            currentFg = Color(r, g, b)
                            idx += 4
                        }
                    }
                }
                48 -> {
                    // Extended background: 48;5;n or 48;2;r;g;b
                    if (idx + 1 < csiParamCount && csiParams[idx + 1] == 5) {
                        if (idx + 2 < csiParamCount) {
                            val colorIdx = csiParams[idx + 2]
                            currentBg = decode256Color(colorIdx)
                            idx += 2
                        }
                    } else if (idx + 1 < csiParamCount && csiParams[idx + 1] == 2) {
                        if (idx + 4 < csiParamCount) {
                            val r = csiParams[idx + 2].coerceIn(0, 255)
                            val g = csiParams[idx + 3].coerceIn(0, 255)
                            val b = csiParams[idx + 4].coerceIn(0, 255)
                            currentBg = Color(r, g, b)
                            idx += 4
                        }
                    }
                }
            }
            idx++
        }
        refreshCachedPrimitiveStyle()
    }

    private fun decode256Color(index: Int): Color {
        return when (index) {
            in 0..15 -> theme.getAnsiColor(index)
            in 16..255 -> color256Cache[index]
            else -> theme.foreground
        }
    }

    private fun resetSgr() {
        currentFg = null
        currentBg = null
        isBold = false
        isItalic = false
        isUnderline = false
        isUndercurl = false
        isStrikethrough = false
        isInverse = false
        isBlink = false
        cachedFgArgb = 0
        cachedBgArgb = 0
        cachedStyleFlags = 0
    }

    private fun handleOsc(c: Char) {
        if (c == '\u0007' || c == '\u001b') {
            executeOsc(oscBuffer.toString())
            oscBuffer.setLength(0)
            state = if (c == '\u001b') State.STRING_TERMINATOR else State.NORMAL
        } else if (oscBuffer.length < 4096) {
            oscBuffer.append(c)
        }
    }

    private fun executeOsc(data: String) {
        val semiIdx = data.indexOf(';')
        if (semiIdx <= 0) return
        val command = data.substring(0, semiIdx).toIntOrNull() ?: return
        val payload = data.substring(semiIdx + 1)

        when (command) {
            0, 2 -> onTitleChanged?.invoke(payload)
            7 -> {
                val cleanPath = if (payload.startsWith("file://")) {
                    val afterScheme = payload.substring(7)
                    val slashIdx = afterScheme.indexOf('/')
                    if (slashIdx != -1) afterScheme.substring(slashIdx) else "/"
                } else payload
                onCwdChanged?.invoke(cleanPath)
            }
        }
    }

    private fun handleKittyGraphics(c: Char) {
        if (c == '\u001b') {
            val fullCmd = kittyBuffer.toString().removePrefix("G")
            val img = KittyGraphics.parseGraphicsCommand(fullCmd, buffer.cursorCol, buffer.cursorRow)
            if (img != null) {
                buffer.markAllDirty()
            }
            kittyBuffer.setLength(0)
            state = State.STRING_TERMINATOR
        } else {
            kittyBuffer.append(c)
        }
    }
}

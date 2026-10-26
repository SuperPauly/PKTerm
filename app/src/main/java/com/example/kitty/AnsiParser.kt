package com.example.kitty

import androidx.compose.ui.graphics.Color
import com.example.theme.RainglowTheme
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

class AnsiParser(
    private val buffer: TerminalBuffer,
    var theme: RainglowTheme = com.example.theme.RainglowThemes.Aztec,
    private val onTitleChanged: ((String) -> Unit)? = null,
    private val onCwdChanged: ((String) -> Unit)? = null,
    private val onBell: (() -> Unit)? = null,
    private val onOscNotification: ((oscCode: Int, title: String, message: String, uri: String?, clipboardText: String?) -> Unit)? = null,
    private val onResponseNeeded: ((ByteArray) -> Unit)? = null
) {
    private enum class State {
        NORMAL,
        ESC,
        ESC_CHARSET,
        CSI,
        OSC,
        DCS,
        KITTY_GRAPHICS,
        STRING_TERMINATOR
    }

    private var state = State.NORMAL
    private val paramBuffer = StringBuilder(64)
    private val oscBuffer = StringBuilder(256)
    private val dcsBuffer = StringBuilder(256)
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
            State.DCS -> handleDcs(c)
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
            'P' -> {
                dcsBuffer.setLength(0)
                state = State.DCS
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
                buffer.applicationCursorKeysMode = false
                buffer.bracketedPasteMode = false
                buffer.mouseTrackingMode = 0
                buffer.sgrMouseMode = false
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
                            1 -> buffer.applicationCursorKeysMode = true
                            25 -> buffer.isCursorVisible = true
                            47, 1047 -> buffer.setAlternateBuffer(true)
                            1049 -> {
                                buffer.saveCursor()
                                buffer.setAlternateBuffer(true)
                            }
                            1000, 1002, 1003 -> buffer.mouseTrackingMode = csiParams[i]
                            1006 -> buffer.sgrMouseMode = true
                            2004 -> buffer.bracketedPasteMode = true
                        }
                    }
                }
            }
            'l' -> {
                if (isPrivate) {
                    parseCsiParams(startIdx, effectiveEnd)
                    for (i in 0 until csiParamCount) {
                        when (csiParams[i]) {
                            1 -> buffer.applicationCursorKeysMode = false
                            25 -> buffer.isCursorVisible = false
                            47, 1047 -> buffer.setAlternateBuffer(false)
                            1049 -> {
                                buffer.setAlternateBuffer(false)
                                buffer.restoreCursor()
                            }
                            1000, 1002, 1003 -> buffer.mouseTrackingMode = 0
                            1006 -> buffer.sgrMouseMode = false
                            2004 -> buffer.bracketedPasteMode = false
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
                when {
                    firstChar == '>' -> {
                        // Secondary Device Attributes (DA2) queried by tmux on startup (kitty issue #1241)
                        onResponseNeeded?.invoke("\u001b[>1;4000;29c".toByteArray(Charsets.UTF_8))
                    }
                    firstChar == '\u0000' || !isPrivate -> {
                        // Primary Device Attributes (DA1)
                        onResponseNeeded?.invoke("\u001b[?62;4c".toByteArray(Charsets.UTF_8))
                    }
                }
            }
            'q' -> {
                if (firstChar == '>') {
                    // XTVERSION query (`CSI > q` / `CSI > 0 q`) used by tmux & neovim to detect kitty
                    onResponseNeeded?.invoke("\u001bP>|kitty(0.49.2)\u001b\\".toByteArray(Charsets.UTF_8))
                } else {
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
        } else if (oscBuffer.length < 8192) {
            oscBuffer.append(c)
        }
    }

    private fun handleDcs(c: Char) {
        if (c == '\u0007' || c == '\u001b') {
            executeDcs(dcsBuffer.toString())
            dcsBuffer.setLength(0)
            state = if (c == '\u001b') State.STRING_TERMINATOR else State.NORMAL
        } else if (dcsBuffer.length < 4096) {
            dcsBuffer.append(c)
        }
    }

    private fun executeDcs(data: String) {
        // Handle XTGETTCAP (`ESC P + q <hex> ESC \`) queried by tmux (see kitty issue #1241)
        if (data.startsWith("+q")) {
            val hexQuery = data.substring(2)
            val reply = if (hexQuery.equals("544e", ignoreCase = true)) {
                // 544e = "TN" (Terminal Name) -> "xterm-kitty" (787465726d2d6b69747479)
                "\u001bP1+r$hexQuery=787465726d2d6b69747479\u001b\\"
            } else {
                // Reply with valid negative response `ESC P 0 + r ESC \` so tmux never stalls waiting
                "\u001bP0+r$hexQuery\u001b\\"
            }
            onResponseNeeded?.invoke(reply.toByteArray(Charsets.UTF_8))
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
            8 -> {
                // OSC 8: ESC ] 8 ; params ; uri ST (Hyperlink)
                val secondSemi = payload.indexOf(';')
                if (secondSemi != -1) {
                    val uri = payload.substring(secondSemi + 1).trim()
                    if (uri.isNotEmpty() && (uri.startsWith("http://") || uri.startsWith("https://"))) {
                        onOscNotification?.invoke(
                            8,
                            "Terminal Hyperlink (OSC 8)",
                            uri,
                            uri,
                            null
                        )
                    }
                }
            }
            9 -> {
                // OSC 9: ESC ] 9 ; <message> ST (iTerm2 / ConEmu notification)
                val msg = payload.trim()
                if (msg.isNotEmpty()) {
                    onOscNotification?.invoke(
                        9,
                        "Terminal Alert (OSC 9)",
                        msg,
                        null,
                        null
                    )
                }
            }
            52 -> {
                // OSC 52: ESC ] 52 ; c ; <base64> ST (Clipboard copy + notification)
                val secondSemi = payload.indexOf(';')
                val b64 = if (secondSemi != -1) payload.substring(secondSemi + 1).trim() else payload.trim()
                if (b64.isNotEmpty() && b64 != "?") {
                    val decoded = try {
                        String(java.util.Base64.getDecoder().decode(b64), Charsets.UTF_8)
                    } catch (_: Exception) {
                        b64
                    }
                    if (decoded.isNotEmpty()) {
                        onOscNotification?.invoke(
                            52,
                            "Clipboard Updated (OSC 52)",
                            decoded.take(240),
                            null,
                            decoded
                        )
                    }
                }
            }
            99 -> {
                // OSC 99: ESC ] 99 ; <metadata> ; <payload> ST (Kitty Notification Protocol)
                val secondSemi = payload.indexOf(';')
                val metaPart = if (secondSemi != -1) payload.substring(0, secondSemi) else ""
                val rawBody = if (secondSemi != -1) payload.substring(secondSemi + 1) else payload
                val isBase64 = metaPart.split(':').any { it == "e=1" }
                val decodedBody = if (isBase64) {
                    try {
                        String(java.util.Base64.getDecoder().decode(rawBody), Charsets.UTF_8)
                    } catch (_: Exception) {
                        rawBody
                    }
                } else {
                    rawBody
                }
                if (decodedBody.isNotBlank()) {
                    onOscNotification?.invoke(
                        99,
                        "Kitty Notification (OSC 99)",
                        decodedBody.trim(),
                        null,
                        null
                    )
                }
            }
            777 -> {
                // OSC 777: ESC ] 777 ; notify ; <title> ; <body> ST (rxvt / urxvt / foot / VTE notification)
                val parts = payload.split(';', limit = 3)
                if (parts.isNotEmpty() && parts[0].equals("notify", ignoreCase = true)) {
                    val title = parts.getOrNull(1)?.trim()?.ifEmpty { "Terminal Alert (OSC 777)" } ?: "Terminal Alert (OSC 777)"
                    val body = parts.getOrNull(2)?.trim() ?: parts.getOrNull(1)?.trim() ?: ""
                    if (body.isNotEmpty()) {
                        onOscNotification?.invoke(
                            777,
                            title,
                            body,
                            null,
                            null
                        )
                    }
                } else if (payload.isNotBlank()) {
                    onOscNotification?.invoke(
                        777,
                        "Terminal Alert (OSC 777)",
                        payload.trim(),
                        null,
                        null
                    )
                }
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

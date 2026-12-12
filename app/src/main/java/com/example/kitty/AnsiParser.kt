package com.example.kitty

import androidx.compose.ui.graphics.Color
import com.example.core.terminal.KittyGraphicsStore
import com.example.theme.RainglowTheme
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

private const val MAX_KITTY_COMMAND_CHARS = KittyGraphicsStore.DEFAULT_BUDGET_BYTES * 4L / 3 + 1024

class AnsiParser(
    private val buffer: TerminalBuffer,
    var theme: RainglowTheme = com.example.theme.RainglowThemes.Aztec,
    private val onTitleChanged: ((String) -> Unit)? = null,
    private val onCwdChanged: ((String) -> Unit)? = null,
    private val onBell: (() -> Unit)? = null,
    private val onOscNotification: (
        (oscCode: Int, title: String, message: String, uri: String?, clipboardText: String?) -> Unit
    )? = null,
    private val onResponseNeeded: ((ByteArray) -> Unit)? = null,
    var onRemoteMacroLookup: ((macroName: String) -> String?)? = null,
    private val isAppInForeground: () -> Boolean = { true }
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
    private var kittyCommandOverflow = false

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
    private var currentUnderlineColor: Color? = null
    private var isBold = false
    private var isDim = false
    private var isItalic = false
    private var isUnderline = false
    private var isDoubleUnderline = false
    private var isUndercurl = false
    private var isDottedUnderline = false
    private var isDashedUnderline = false
    private var isOverline = false
    private var isStrikethrough = false
    private var isInverse = false
    private var isBlink = false
    private var isConcealed = false

    private var pendingCharsetTarget: Char = '('
    private val sgrSubParams = IntArray(16)

    // Pre-packed primitive style state updated on SGR changes for zero-overhead character writes
    private var cachedFgArgb: Int = 0
    private var cachedBgArgb: Int = 0
    private var cachedUnderlineArgb: Int = 0
    private var cachedStyleFlags: Int = 0

    private fun colorToArgbInt(color: Color): Int {
        val a = (color.alpha * 255.0f + 0.5f).toInt().coerceIn(0, 255)
        val r = (color.red * 255.0f + 0.5f).toInt().coerceIn(0, 255)
        val g = (color.green * 255.0f + 0.5f).toInt().coerceIn(0, 255)
        val b = (color.blue * 255.0f + 0.5f).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun refreshCachedPrimitiveStyle() {
        val fg = currentFg
        val bg = currentBg
        val ul = currentUnderlineColor
        cachedFgArgb = fg?.let { colorToArgbInt(it) } ?: 0
        cachedBgArgb = bg?.let { colorToArgbInt(it) } ?: 0
        cachedUnderlineArgb = ul?.let { colorToArgbInt(it) } ?: 0
        cachedStyleFlags = TerminalBuffer.packStyleFlags(
            bold = isBold,
            italic = isItalic,
            underline = isUnderline,
            undercurl = isUndercurl,
            strikethrough = isStrikethrough,
            inverse = isInverse,
            blink = isBlink,
            hasFg = fg != null,
            hasBg = bg != null,
            dim = isDim,
            doubleUnderline = isDoubleUnderline,
            dottedUnderline = isDottedUnderline,
            dashedUnderline = isDashedUnderline,
            overline = isOverline,
            conceal = isConcealed,
            hasUnderlineColor = ul != null
        )
    }

    @Synchronized
    fun updateTheme(newTheme: RainglowTheme) {
        val oldTheme = this.theme
        this.theme = newTheme
        fun remapColor(c: Color?): Color? {
            if (c == null) return null
            if (c == oldTheme.foreground) return newTheme.foreground
            if (c == oldTheme.background) return newTheme.background
            if (c == oldTheme.cursor) return newTheme.cursor
            if (c == oldTheme.selection) return newTheme.selection
            for (i in 0 until 16) {
                if (c == oldTheme.getAnsiColor(i)) return newTheme.getAnsiColor(i)
            }
            return c
        }
        currentFg = remapColor(currentFg)
        currentBg = remapColor(currentBg)
        currentUnderlineColor = remapColor(currentUnderlineColor)
        refreshCachedPrimitiveStyle()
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
                when (pendingCharsetTarget) {
                    '(' -> buffer.g0Charset = c
                    ')' -> buffer.g1Charset = c
                    '#' -> {
                        if (c == '8') {
                            buffer.decaln()
                        }
                    }
                }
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

    private var pendingHighSurrogate: Char = '\u0000'

    private fun flushPendingHighSurrogate() {
        val high = pendingHighSurrogate
        if (high != '\u0000') {
            pendingHighSurrogate = '\u0000'
            buffer.writeCodePointPrimitive(
                codePoint = high.code,
                fgArgbColor = cachedFgArgb,
                bgArgbColor = cachedBgArgb,
                packedStyleFlags = cachedStyleFlags,
                underlineArgbColor = cachedUnderlineArgb
            )
        }
    }

    private fun handleNormal(c: Char) {
        if (pendingHighSurrogate != '\u0000') {
            if (c.isLowSurrogate()) {
                val cp = Character.toCodePoint(pendingHighSurrogate, c)
                pendingHighSurrogate = '\u0000'
                if (buffer.oscState.isCapturingClipboard1337) {
                    buffer.oscState.appendClipboardCapture1337(String(Character.toChars(cp)))
                }
                buffer.writeCodePointPrimitive(
                    codePoint = cp,
                    fgArgbColor = cachedFgArgb,
                    bgArgbColor = cachedBgArgb,
                    packedStyleFlags = cachedStyleFlags,
                    underlineArgbColor = cachedUnderlineArgb
                )
                return
            } else {
                flushPendingHighSurrogate()
            }
        }

        when {
            c == '\u001b' -> {
                state = State.ESC
            }
            c == '\u0007' -> {
                onBell?.invoke()
            }
            c.isHighSurrogate() -> {
                pendingHighSurrogate = c
            }
            else -> {
                if (buffer.oscState.isCapturingClipboard1337) {
                    buffer.oscState.appendClipboardCapture1337(c.toString())
                }
                buffer.writeCodePointPrimitive(
                    codePoint = c.code,
                    fgArgbColor = cachedFgArgb,
                    bgArgbColor = cachedBgArgb,
                    packedStyleFlags = cachedStyleFlags,
                    underlineArgbColor = cachedUnderlineArgb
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
                kittyCommandOverflow = false
                state = State.KITTY_GRAPHICS
            }
            '(', ')', '*', '+', '#' -> {
                pendingCharsetTarget = c
                state = State.ESC_CHARSET
            }
            '7' -> {
                saveCursorAndAttributes()
                state = State.NORMAL
            }
            '8' -> {
                restoreCursorAndAttributes()
                state = State.NORMAL
            }
            'H' -> {
                buffer.setTabStopAtCursor()
                state = State.NORMAL
            }
            'D' -> {
                buffer.index()
                state = State.NORMAL
            }
            'E' -> {
                val screen = if (buffer.isAlternateBuffer) null else buffer
                if (buffer.cursorRow in 0 until buffer.rows) {
                    buffer.getVisiblePrimitiveRow(buffer.cursorRow).wrapped = false
                }
                buffer.pendingWrap = false
                buffer.cursorCol = 0
                buffer.index()
                state = State.NORMAL
            }
            'M' -> {
                buffer.reverseIndex()
                state = State.NORMAL
            }
            'c' -> {
                resetSgr()
                buffer.fullReset()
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

    private fun saveCursorAndAttributes() {
        buffer.saveCursor(
            fgColor = currentFg,
            bgColor = currentBg,
            underlineColor = currentUnderlineColor,
            isBold = isBold,
            isDim = isDim,
            isItalic = isItalic,
            isUnderline = isUnderline,
            isDoubleUnderline = isDoubleUnderline,
            isUndercurl = isUndercurl,
            isDottedUnderline = isDottedUnderline,
            isDashedUnderline = isDashedUnderline,
            isOverline = isOverline,
            isStrikethrough = isStrikethrough,
            isInverse = isInverse,
            isBlink = isBlink,
            isConcealed = isConcealed
        )
    }

    private fun restoreCursorAndAttributes() {
        val state = buffer.restoreCursor()
        currentFg = state.fgColor
        currentBg = state.bgColor
        currentUnderlineColor = state.underlineColor
        isBold = state.isBold
        isDim = state.isDim
        isItalic = state.isItalic
        isUnderline = state.isUnderline
        isDoubleUnderline = state.isDoubleUnderline
        isUndercurl = state.isUndercurl
        isDottedUnderline = state.isDottedUnderline
        isDashedUnderline = state.isDashedUnderline
        isOverline = state.isOverline
        isStrikethrough = state.isStrikethrough
        isInverse = state.isInverse
        isBlink = state.isBlink
        isConcealed = state.isConcealed
        refreshCachedPrimitiveStyle()
    }

    /**
     * Emits `CSI I` (focus in) or `CSI O` (focus out) via [onResponseNeeded] when `DECSET 1004`
     * ([TerminalBuffer.focusReportingMode]) is enabled.
     */
    fun reportFocusChanged(focused: Boolean) {
        val bytes = buffer.encodeFocusEvent(focused) ?: return
        onResponseNeeded?.invoke(bytes)
    }

    private fun handleCsi(c: Char) {
        when {
            c == '\u001b' -> {
                paramBuffer.setLength(0)
                state = State.ESC
            }
            c == '\u0018' || c == '\u001a' -> {
                // CAN or SUB aborts the current CSI sequence
                paramBuffer.setLength(0)
                state = State.NORMAL
            }
            c == '\u0007' -> {
                onBell?.invoke()
            }
            c in '\u0020'..'\u003f' -> {
                // ECMA-48 parameter bytes (0x30..0x3F) and intermediate bytes (0x20..0x2F: SP, !, ", #, $, etc.)
                if (paramBuffer.length < 256) {
                    paramBuffer.append(c)
                }
            }
            c in '\u0040'..'\u007e' -> {
                executeCsi(c)
                paramBuffer.setLength(0)
                state = State.NORMAL
            }
            c < '\u0020' -> {
                // Execute C0 control characters embedded inside CSI without leaving State.CSI
                handleNormal(c)
            }
            else -> {
                paramBuffer.setLength(0)
                state = State.NORMAL
            }
        }
    }

    /**
     * Zero-allocation parser that extracts semicolon/colon separated integer parameters from [paramBuffer]
     * starting at [startIndex] into [csiParams], clamping each integer at 65535 to prevent overflow.
     */
    internal fun parseCsiParams(startIndex: Int, endIndex: Int = paramBuffer.length) {
        csiParamCount = 0
        if (startIndex >= endIndex) return

        var currentVal = -1
        for (i in startIndex until endIndex) {
            val ch = paramBuffer[i]
            when {
                ch in '0'..'9' -> {
                    val digit = ch - '0'
                    currentVal = if (currentVal < 0) {
                        digit
                    } else {
                        (currentVal * 10 + digit).coerceAtMost(65535)
                    }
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

    internal fun getLastParsedCsiParams(): IntArray = csiParams.copyOf(csiParamCount)

    private fun getParamOrDefault(index: Int, defaultVal: Int): Int {
        if (index >= csiParamCount) return defaultVal
        val v = csiParams[index]
        return if (v <= 0) defaultVal else v
    }

    private fun executeCsi(cmd: Char) {
        val len = paramBuffer.length
        val firstChar = if (len > 0) paramBuffer[0] else '\u0000'
        val privatePrefix = if (firstChar == '?' || firstChar == '>' || firstChar == '<' || firstChar == '=') {
            firstChar
        } else {
            '\u0000'
        }
        val isPrivate = privatePrefix == '?'
        val startIdx = if (privatePrefix != '\u0000') 1 else 0

        // Split ECMA-48 parameter bytes (0x30..0x3F) from trailing intermediate bytes (0x20..0x2F)
        var effectiveEnd = startIdx
        while (effectiveEnd < len && paramBuffer[effectiveEnd] in '\u0030'..'\u003f') {
            effectiveEnd++
        }
        val intermediate = if (effectiveEnd < len) {
            paramBuffer.substring(effectiveEnd, len)
        } else {
            ""
        }

        // Handle sequences distinguished by intermediate bytes ($, !, ") first
        if (intermediate.isNotEmpty()) {
            when (cmd) {
                'p' -> {
                    when (intermediate) {
                        "$" -> {
                            // DECRQM (Request Mode): `CSI ? Ps $ p` or `CSI Ps $ p`
                            parseCsiParams(startIdx, effectiveEnd)
                            val mode = if (csiParamCount > 0) csiParams[0] else 0
                            if (privatePrefix == '?') {
                                val pm = queryDecPrivateMode(mode)
                                onResponseNeeded?.invoke("\u001b[?$mode;$pm\$y".toByteArray(Charsets.UTF_8))
                            } else if (privatePrefix == '\u0000') {
                                val pm = queryAnsiStandardMode(mode)
                                onResponseNeeded?.invoke("\u001b[$mode;$pm\$y".toByteArray(Charsets.UTF_8))
                            }
                        }
                        "!" -> {
                            // DECSTR (Soft Terminal Reset): `CSI ! p`
                            if (privatePrefix == '\u0000') {
                                resetSgr()
                                buffer.softReset()
                            }
                        }
                    }
                }
                'q' -> {
                    if (intermediate == " " && privatePrefix == '\u0000') {
                        // DECSCUSR (`CSI Ps SP q` — Set Cursor Style)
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
            return
        }

        when (cmd) {
            'm' -> {
                when (privatePrefix) {
                    '\u0000' -> handleSgr(startIdx, effectiveEnd)
                    '>' -> {
                        // xterm modifyOtherKeys (`CSI > 4 ; Pv m` / `CSI > 4 m`)
                        parseCsiParams(startIdx, effectiveEnd)
                        if (csiParamCount == 0 || csiParams[0] == 4) {
                            buffer.modifyOtherKeysMode = if (csiParamCount >= 2) csiParams[1] else 0
                        }
                    }
                    '?' -> {
                        // xterm query key modifier options (`CSI ? 4 m` -> `CSI > 4 ; Pv m`)
                        parseCsiParams(startIdx, effectiveEnd)
                        if (csiParamCount > 0 && csiParams[0] == 4) {
                            onResponseNeeded?.invoke(
                                "\u001b[>4;${buffer.modifyOtherKeysMode}m".toByteArray(Charsets.UTF_8)
                            )
                        }
                    }
                }
            }
            'H', 'f' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                val row = getParamOrDefault(0, 1) - 1
                val col = getParamOrDefault(1, 1) - 1
                buffer.moveCursorTo(row, col)
            }
            'A' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.pendingWrap = false
                val minRow = if (buffer.originMode || buffer.cursorRow >= buffer.scrollTop) buffer.scrollTop else 0
                buffer.cursorRow = (buffer.cursorRow - n).coerceAtLeast(minRow)
            }
            'B' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.pendingWrap = false
                val maxRow = if (buffer.originMode || buffer.cursorRow <= buffer.scrollBottom) buffer.scrollBottom else buffer.rows - 1
                buffer.cursorRow = (buffer.cursorRow + n).coerceAtMost(maxRow)
            }
            'C' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.pendingWrap = false
                buffer.cursorCol = (buffer.cursorCol + n).coerceAtMost(buffer.cols - 1)
            }
            'D' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.pendingWrap = false
                buffer.cursorCol = (buffer.cursorCol - n).coerceAtLeast(0)
            }
            'E' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.pendingWrap = false
                buffer.cursorRow = (buffer.cursorRow + n).coerceAtMost(buffer.effectiveMaxRow)
                buffer.cursorCol = 0
            }
            'F' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                val n = getParamOrDefault(0, 1)
                buffer.pendingWrap = false
                buffer.cursorRow = (buffer.cursorRow - n).coerceAtLeast(buffer.effectiveMinRow)
                buffer.cursorCol = 0
            }
            'G', '`' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                val col = getParamOrDefault(0, 1) - 1
                buffer.pendingWrap = false
                buffer.cursorCol = col.coerceIn(0, buffer.cols - 1)
            }
            'd' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                val row = getParamOrDefault(0, 1) - 1
                buffer.moveCursorRowTo(row)
            }
            'I' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                buffer.forwardTab(getParamOrDefault(0, 1))
            }
            'Z' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                buffer.backwardTab(getParamOrDefault(0, 1))
            }
            'g' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                val mode = if (csiParamCount > 0) csiParams[0] else 0
                buffer.clearTabStop(mode)
            }
            'b' -> {
                if (privatePrefix == '>') {
                    handleDecMode2034Query(startIdx, effectiveEnd)
                    return
                }
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                if (csiParamCount >= 2 && csiParams[0] >= 0x20) {
                    val cp = csiParams[0]
                    val count = csiParams[1].coerceIn(1, 65535)
                    if (buffer.lastGraphicCodePoint != cp) {
                        buffer.writeCodePointPrimitive(
                            codePoint = cp,
                            fgArgbColor = cachedFgArgb,
                            bgArgbColor = cachedBgArgb,
                            packedStyleFlags = cachedStyleFlags,
                            underlineArgbColor = cachedUnderlineArgb
                        )
                    }
                    repeat(count) {
                        buffer.writeCodePointPrimitive(
                            codePoint = cp,
                            fgArgbColor = cachedFgArgb,
                            bgArgbColor = cachedBgArgb,
                            packedStyleFlags = cachedStyleFlags,
                            underlineArgbColor = cachedUnderlineArgb
                        )
                    }
                } else {
                    val count = getParamOrDefault(0, 1).coerceIn(1, 65535)
                    val lastCp = buffer.lastGraphicCodePoint
                    if (lastCp >= 0x20) {
                        repeat(count) {
                            buffer.writeCodePointPrimitive(
                                codePoint = lastCp,
                                fgArgbColor = cachedFgArgb,
                                bgArgbColor = cachedBgArgb,
                                packedStyleFlags = cachedStyleFlags,
                                underlineArgbColor = cachedUnderlineArgb
                            )
                        }
                    }
                }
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
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                buffer.insertBlankChars(getParamOrDefault(0, 1))
            }
            'P' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                buffer.deleteChars(getParamOrDefault(0, 1))
            }
            'X' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                buffer.eraseChars(getParamOrDefault(0, 1))
            }
            'L' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                buffer.insertLines(getParamOrDefault(0, 1))
            }
            'M' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                buffer.deleteLines(getParamOrDefault(0, 1))
            }
            'S' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                buffer.scrollUp(getParamOrDefault(0, 1))
            }
            'T' -> {
                if (privatePrefix != '\u0000') return
                parseCsiParams(startIdx, effectiveEnd)
                buffer.scrollDown(getParamOrDefault(0, 1))
            }
            'r' -> {
                if (privatePrefix == '\u0000') {
                    parseCsiParams(startIdx, effectiveEnd)
                    val top = getParamOrDefault(0, 1)
                    val bottom = if (csiParamCount >= 2 && csiParams[1] > 0) csiParams[1] else buffer.rows
                    buffer.setScrollRegion(top, bottom)
                }
            }
            's' -> {
                if (privatePrefix == '\u0000') {
                    saveCursorAndAttributes()
                }
            }
            'u' -> {
                // Kitty keyboard protocol progressive enhancement or restore cursor
                when (privatePrefix) {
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
                        restoreCursorAndAttributes()
                    }
                }
            }
            'h' -> {
                parseCsiParams(startIdx, effectiveEnd)
                if (isPrivate) {
                    for (i in 0 until csiParamCount) {
                        when (csiParams[i]) {
                            1 -> buffer.applicationCursorKeysMode = true
                            6 -> buffer.setOriginMode(true)
                            7 -> buffer.autoWrapMode = true
                            25 -> buffer.isCursorVisible = true
                            47, 1047 -> buffer.setAlternateBuffer(true)
                            1049 -> {
                                saveCursorAndAttributes()
                                buffer.setAlternateBuffer(true)
                            }
                            1000, 1002, 1003 -> buffer.mouseTrackingMode = csiParams[i]
                            1004 -> buffer.focusReportingMode = true
                            1006 -> buffer.sgrMouseMode = true
                            1007 -> buffer.alternateScrollMode = true
                            2004 -> buffer.bracketedPasteMode = true
                            2026 -> buffer.synchronizedOutputMode = true
                            2034 -> {
                                val token = buffer.oscState.enableSbquery()
                                if (token != null) {
                                    onResponseNeeded?.invoke(
                                        "\u001bP>2034;1b${token[0]};${token[1]};${token[2]};${token[3]}\u001b\\".toByteArray(
                                            Charsets.UTF_8
                                        )
                                    )
                                }
                            }
                        }
                    }
                } else if (privatePrefix == '\u0000') {
                    for (i in 0 until csiParamCount) {
                        when (csiParams[i]) {
                            4 -> buffer.insertMode = true
                            20 -> buffer.lineFeedNewLineMode = true
                        }
                    }
                }
            }
            'l' -> {
                parseCsiParams(startIdx, effectiveEnd)
                if (isPrivate) {
                    for (i in 0 until csiParamCount) {
                        when (csiParams[i]) {
                            1 -> buffer.applicationCursorKeysMode = false
                            6 -> buffer.setOriginMode(false)
                            7 -> buffer.autoWrapMode = false
                            25 -> buffer.isCursorVisible = false
                            47, 1047 -> buffer.setAlternateBuffer(false)
                            1049 -> {
                                buffer.setAlternateBuffer(false)
                                restoreCursorAndAttributes()
                            }
                            1000, 1002, 1003 -> buffer.mouseTrackingMode = 0
                            1004 -> buffer.focusReportingMode = false
                            1006 -> buffer.sgrMouseMode = false
                            1007 -> buffer.alternateScrollMode = false
                            2004 -> buffer.bracketedPasteMode = false
                            2026 -> buffer.synchronizedOutputMode = false
                            2034 -> buffer.oscState.disableSbquery()
                        }
                    }
                } else if (privatePrefix == '\u0000') {
                    for (i in 0 until csiParamCount) {
                        when (csiParams[i]) {
                            4 -> buffer.insertMode = false
                            20 -> buffer.lineFeedNewLineMode = false
                        }
                    }
                }
            }
            'n' -> {
                parseCsiParams(startIdx, effectiveEnd)
                if (privatePrefix == '\u0000' && csiParamCount > 0) {
                    when (csiParams[0]) {
                        5 -> onResponseNeeded?.invoke("\u001b[0n".toByteArray(Charsets.UTF_8))
                        6 -> {
                            val r = (if (buffer.originMode) (buffer.cursorRow - buffer.scrollTop).coerceAtLeast(0) else buffer.cursorRow) + 1
                            val c = buffer.cursorCol + 1
                            onResponseNeeded?.invoke("\u001b[$r;${c}R".toByteArray(Charsets.UTF_8))
                        }
                    }
                }
            }
            'c' -> {
                when (privatePrefix) {
                    '>' -> {
                        // Secondary Device Attributes (DA2) queried by tmux on startup (kitty issue #1241)
                        onResponseNeeded?.invoke("\u001b[>1;4000;29c".toByteArray(Charsets.UTF_8))
                    }
                    '\u0000' -> {
                        // Primary Device Attributes (DA1)
                        onResponseNeeded?.invoke("\u001b[?62;4c".toByteArray(Charsets.UTF_8))
                    }
                }
            }
            'q' -> {
                if (privatePrefix == '>') {
                    // XTVERSION query (`CSI > q` / `CSI > 0 q`) used by tmux & neovim to detect kitty
                    onResponseNeeded?.invoke("\u001bP>|kitty(0.49.2)\u001b\\".toByteArray(Charsets.UTF_8))
                } else if (privatePrefix == '\u0000') {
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
            't' -> {
                if (privatePrefix == '\u0000') {
                    parseCsiParams(startIdx, effectiveEnd)
                    if (csiParamCount > 0) {
                        when (csiParams[0]) {
                            14 -> {
                                // XTWINOPS 14: Report text area size in pixels -> CSI 4 ; height ; width t
                                val hPx = buffer.effectivePixelHeight
                                val wPx = buffer.effectivePixelWidth
                                onResponseNeeded?.invoke("\u001b[4;$hPx;${wPx}t".toByteArray(Charsets.UTF_8))
                            }
                            16 -> {
                                // XTWINOPS 16: Report character cell size in pixels -> CSI 6 ; height ; width t
                                val cellH = buffer.cellHeightPx.toInt().coerceAtLeast(1)
                                val cellW = buffer.cellWidthPx.toInt().coerceAtLeast(1)
                                onResponseNeeded?.invoke("\u001b[6;$cellH;${cellW}t".toByteArray(Charsets.UTF_8))
                            }
                            18 -> {
                                // XTWINOPS 18: Report size of text area in characters -> CSI 8 ; rows ; cols t
                                onResponseNeeded?.invoke(
                                    "\u001b[8;${buffer.rows};${buffer.cols}t".toByteArray(Charsets.UTF_8)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Returns the DECRPM status value (`Pm`) for a DEC private mode (`CSI ? Ps $ p`):
     * `0` = not recognized, `1` = set (`h`), `2` = reset (`l`).
     */
    private fun queryDecPrivateMode(mode: Int): Int = when (mode) {
        1 -> if (buffer.applicationCursorKeysMode) 1 else 2
        6 -> if (buffer.originMode) 1 else 2
        7 -> if (buffer.autoWrapMode) 1 else 2
        25 -> if (buffer.isCursorVisible) 1 else 2
        47, 1047, 1049 -> if (buffer.isAlternateBuffer) 1 else 2
        1000, 1002, 1003 -> if (buffer.mouseTrackingMode == mode) 1 else 2
        1004 -> if (buffer.focusReportingMode) 1 else 2
        1006 -> if (buffer.sgrMouseMode) 1 else 2
        1007 -> if (buffer.alternateScrollMode) 1 else 2
        2004 -> if (buffer.bracketedPasteMode) 1 else 2
        2026 -> if (buffer.synchronizedOutputMode) 1 else 2
        2034 -> if (buffer.oscState.isSbqueryEnabled) 1 else 2
        else -> 0
    }

    private fun handleDecMode2034Query(startIdx: Int, effectiveEnd: Int) {
        if (!buffer.oscState.isSbqueryEnabled) {
            onResponseNeeded?.invoke("\u001b[>0b".toByteArray(Charsets.UTF_8))
            return
        }
        parseCsiParams(startIdx, effectiveEnd)
        if (csiParamCount < 6) {
            onResponseNeeded?.invoke("\u001b[>2b".toByteArray(Charsets.UTF_8))
            return
        }
        val t1 = csiParams[2]
        val t2 = csiParams[3]
        val t3 = csiParams[4]
        val t4 = csiParams[5]
        if (!buffer.oscState.validateSbqueryToken(t1, t2, t3, t4)) {
            onResponseNeeded?.invoke("\u001b[>3b".toByteArray(Charsets.UTF_8))
            return
        }
        val ps = csiParams[0]
        val pn = csiParams[1]
        if (ps !in 0..3) {
            onResponseNeeded?.invoke("\u001b[>0b".toByteArray(Charsets.UTF_8))
            return
        }
        val blocks = buffer.oscState.getCommandBlocksForSbquery(ps, pn)
        if (blocks.isEmpty()) {
            onResponseNeeded?.invoke("\u001b[>0b".toByteArray(Charsets.UTF_8))
            return
        }
        val json = DecMode2034Formatter.formatBlocksJson(blocks, buffer)
        onResponseNeeded?.invoke("\u001bP>1b$json\u001b\\".toByteArray(Charsets.UTF_8))
    }

    /**
     * Returns the DECRPM status value (`Pm`) for an ANSI standard mode (`CSI Ps $ p`):
     * `0` = not recognized, `1` = set (`h`), `2` = reset (`l`).
     */
    private fun queryAnsiStandardMode(mode: Int): Int = when (mode) {
        4 -> if (buffer.insertMode) 1 else 2
        20 -> if (buffer.lineFeedNewLineMode) 1 else 2
        else -> 0
    }

    private fun clearAllUnderlines() {
        isUnderline = false
        isDoubleUnderline = false
        isUndercurl = false
        isDottedUnderline = false
        isDashedUnderline = false
    }

    /**
     * Parses `:`-delimited subparameters inside `[segStart, segEnd)` of [paramBuffer] into [sgrSubParams],
     * using `-1` for empty subparameters (such as the omitted colorspace in `38:2::r:g:b`).
     */
    private fun parseColonSubParams(segStart: Int, segEnd: Int): Int {
        var count = 0
        var current = 0
        var hasDigits = false
        for (i in segStart until segEnd) {
            val ch = paramBuffer[i]
            if (ch in '0'..'9') {
                current = (current * 10 + (ch - '0')).coerceAtMost(65535)
                hasDigits = true
            } else if (ch == ':') {
                if (count < sgrSubParams.size) {
                    sgrSubParams[count++] = if (hasDigits) current else -1
                }
                current = 0
                hasDigits = false
            }
        }
        if (count < sgrSubParams.size) {
            sgrSubParams[count++] = if (hasDigits) current else -1
        }
        return count
    }

    /**
     * Decodes an ITU T.416 colon-separated color specification (`38/48/58 : 5 : idx` or
     * `38/48/58 : 2 : [colorspace :] r : g : b`).
     */
    private fun decodeColonSubParamColor(subCount: Int): Color? {
        if (subCount < 3) return null
        return when (sgrSubParams[1]) {
            5 -> {
                val colorIdx = sgrSubParams[2]
                if (colorIdx >= 0) decode256Color(colorIdx) else null
            }
            2 -> {
                if (subCount >= 6) {
                    // 38:2:colorspace:r:g:b or 38:2::r:g:b
                    val r = sgrSubParams[3].coerceAtLeast(0).coerceAtMost(255)
                    val g = sgrSubParams[4].coerceAtLeast(0).coerceAtMost(255)
                    val b = sgrSubParams[5].coerceAtLeast(0).coerceAtMost(255)
                    Color(r, g, b)
                } else if (subCount == 5) {
                    // 38:2:r:g:b (5-element colon form without colorspace)
                    val r = sgrSubParams[2].coerceAtLeast(0).coerceAtMost(255)
                    val g = sgrSubParams[3].coerceAtLeast(0).coerceAtMost(255)
                    val b = sgrSubParams[4].coerceAtLeast(0).coerceAtMost(255)
                    Color(r, g, b)
                } else {
                    null
                }
            }
            else -> null
        }
    }

    private fun handleSgr(startIndex: Int, endIndex: Int) {
        if (startIndex >= endIndex) {
            resetSgr()
            return
        }

        // First tokenize top-level `;`-separated segments so colon-separated ITU T.416 subparameters
        // (`38:2::r:g:b`, `48:2::r:g:b`, `58:2::r:g:b`, `4:x`) are handled as atomic groups without
        // leaking colorspace or style subparameters into subsequent SGR codes.
        var segStart = startIndex
        var pendingSemicolonColorTarget = 0 // 0 = none, 38 = fg, 48 = bg, 58 = underline
        var pendingSemicolonColorMode = 0 // 0 = awaiting 2/5, 5 = awaiting 256-idx, 2 = awaiting r,g,b
        var pendingRgbCount = 0
        var pendingR = 0
        var pendingG = 0

        while (segStart <= endIndex) {
            var segEnd = segStart
            while (segEnd < endIndex && paramBuffer[segEnd] != ';') {
                segEnd++
            }

            val subCount = parseColonSubParams(segStart, segEnd)
            val firstVal = if (subCount > 0 && sgrSubParams[0] >= 0) sgrSubParams[0] else 0

            if (pendingSemicolonColorTarget != 0) {
                when (pendingSemicolonColorMode) {
                    0 -> {
                        if (firstVal == 5 || firstVal == 2) {
                            pendingSemicolonColorMode = firstVal
                            pendingRgbCount = 0
                        } else {
                            pendingSemicolonColorTarget = 0
                        }
                    }
                    5 -> {
                        val decoded = decode256Color(firstVal)
                        when (pendingSemicolonColorTarget) {
                            38 -> currentFg = decoded
                            48 -> currentBg = decoded
                            58 -> currentUnderlineColor = decoded
                        }
                        pendingSemicolonColorTarget = 0
                        pendingSemicolonColorMode = 0
                    }
                    2 -> {
                        when (pendingRgbCount) {
                            0 -> {
                                pendingR = firstVal.coerceIn(0, 255)
                                pendingRgbCount = 1
                            }
                            1 -> {
                                pendingG = firstVal.coerceIn(0, 255)
                                pendingRgbCount = 2
                            }
                            2 -> {
                                val b = firstVal.coerceIn(0, 255)
                                val decoded = Color(pendingR, pendingG, b)
                                when (pendingSemicolonColorTarget) {
                                    38 -> currentFg = decoded
                                    48 -> currentBg = decoded
                                    58 -> currentUnderlineColor = decoded
                                }
                                pendingSemicolonColorTarget = 0
                                pendingSemicolonColorMode = 0
                                pendingRgbCount = 0
                            }
                        }
                    }
                }
            } else if (subCount > 1) {
                // Colon-separated subparameter group (e.g., `4:3`, `38:2::255:128:0`, `58:5:196`)
                when (firstVal) {
                    4 -> {
                        clearAllUnderlines()
                        when (sgrSubParams[1]) {
                            0 -> { /* underline off */ }
                            1, -1 -> isUnderline = true
                            2 -> isDoubleUnderline = true
                            3 -> isUndercurl = true
                            4 -> isDottedUnderline = true
                            5 -> isDashedUnderline = true
                            else -> isUnderline = true
                        }
                    }
                    38 -> decodeColonSubParamColor(subCount)?.let { currentFg = it }
                    48 -> decodeColonSubParamColor(subCount)?.let { currentBg = it }
                    58 -> decodeColonSubParamColor(subCount)?.let { currentUnderlineColor = it }
                }
            } else {
                when (firstVal) {
                    0 -> resetSgr()
                    1 -> isBold = true
                    2 -> isDim = true
                    3 -> isItalic = true
                    4 -> {
                        clearAllUnderlines()
                        isUnderline = true
                    }
                    5, 6 -> isBlink = true
                    7 -> isInverse = true
                    8 -> isConcealed = true
                    9 -> isStrikethrough = true
                    21 -> {
                        clearAllUnderlines()
                        isDoubleUnderline = true
                    }
                    22 -> {
                        isBold = false
                        isDim = false
                    }
                    23 -> isItalic = false
                    24 -> clearAllUnderlines()
                    25 -> isBlink = false
                    27 -> isInverse = false
                    28 -> isConcealed = false
                    29 -> isStrikethrough = false

                    in 30..37 -> currentFg = decode256Color(firstVal - 30)
                    38 -> {
                        pendingSemicolonColorTarget = 38
                        pendingSemicolonColorMode = 0
                    }
                    39 -> currentFg = null
                    in 40..47 -> currentBg = decode256Color(firstVal - 40)
                    48 -> {
                        pendingSemicolonColorTarget = 48
                        pendingSemicolonColorMode = 0
                    }
                    49 -> currentBg = null

                    53 -> isOverline = true
                    55 -> isOverline = false
                    58 -> {
                        pendingSemicolonColorTarget = 58
                        pendingSemicolonColorMode = 0
                    }
                    59 -> currentUnderlineColor = null

                    in 90..97 -> currentFg = decode256Color(firstVal - 90 + 8)
                    in 100..107 -> currentBg = decode256Color(firstVal - 100 + 8)
                }
            }

            if (segEnd >= endIndex) break
            segStart = segEnd + 1
        }

        refreshCachedPrimitiveStyle()
    }

    private fun decode256Color(index: Int): Color {
        if (index in 0..255) {
            buffer.dynamicPaletteOverrides[index]?.let { return it }
        }
        return when (index) {
            in 0..15 -> theme.getAnsiColor(index)
            in 16..255 -> color256Cache[index]
            else -> buffer.dynamicFgOverride ?: theme.foreground
        }
    }

    private fun formatOscRgb(color: Color): String {
        val r8 = (color.red * 255.0f + 0.5f).toInt().coerceIn(0, 255)
        val g8 = (color.green * 255.0f + 0.5f).toInt().coerceIn(0, 255)
        val b8 = (color.blue * 255.0f + 0.5f).toInt().coerceIn(0, 255)
        val r16 = r8 * 0x0101
        val g16 = g8 * 0x0101
        val b16 = b8 * 0x0101
        return java.lang.String.format(java.util.Locale.US, "rgb:%04x/%04x/%04x", r16, g16, b16)
    }

    private fun parseHexComponentTo8Bit(hex: String): Int? {
        val v = hex.toIntOrNull(16) ?: return null
        return when (hex.length) {
            1 -> (v * 17).coerceIn(0, 255)
            2 -> v.coerceIn(0, 255)
            3 -> (v ushr 4).coerceIn(0, 255)
            4 -> (v ushr 8).coerceIn(0, 255)
            else -> null
        }
    }

    private fun parseOscColorSpec(spec: String): Color? {
        val s = spec.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("rgb:", ignoreCase = true)) {
            val comps = s.substring(4).split('/')
            if (comps.size != 3) return null
            val r = parseHexComponentTo8Bit(comps[0]) ?: return null
            val g = parseHexComponentTo8Bit(comps[1]) ?: return null
            val b = parseHexComponentTo8Bit(comps[2]) ?: return null
            return Color(r, g, b)
        }
        if (s.startsWith("rgbi:", ignoreCase = true)) {
            val comps = s.substring(5).split('/')
            if (comps.size != 3) return null
            val r = comps[0].toFloatOrNull()?.coerceIn(0f, 1f) ?: return null
            val g = comps[1].toFloatOrNull()?.coerceIn(0f, 1f) ?: return null
            val b = comps[2].toFloatOrNull()?.coerceIn(0f, 1f) ?: return null
            return Color(r, g, b)
        }
        if (s.startsWith("#")) {
            val hex = s.substring(1)
            return when (hex.length) {
                3 -> {
                    val r = parseHexComponentTo8Bit(hex.substring(0, 1)) ?: return null
                    val g = parseHexComponentTo8Bit(hex.substring(1, 2)) ?: return null
                    val b = parseHexComponentTo8Bit(hex.substring(2, 3)) ?: return null
                    Color(r, g, b)
                }
                6 -> {
                    val r = parseHexComponentTo8Bit(hex.substring(0, 2)) ?: return null
                    val g = parseHexComponentTo8Bit(hex.substring(2, 4)) ?: return null
                    val b = parseHexComponentTo8Bit(hex.substring(4, 6)) ?: return null
                    Color(r, g, b)
                }
                9 -> {
                    val r = parseHexComponentTo8Bit(hex.substring(0, 3)) ?: return null
                    val g = parseHexComponentTo8Bit(hex.substring(3, 6)) ?: return null
                    val b = parseHexComponentTo8Bit(hex.substring(6, 9)) ?: return null
                    Color(r, g, b)
                }
                12 -> {
                    val r = parseHexComponentTo8Bit(hex.substring(0, 4)) ?: return null
                    val g = parseHexComponentTo8Bit(hex.substring(4, 8)) ?: return null
                    val b = parseHexComponentTo8Bit(hex.substring(8, 12)) ?: return null
                    Color(r, g, b)
                }
                else -> null
            }
        }
        return null
    }

    private fun handleOsc4Palette(payload: String, terminator: String) {
        val parts = payload.split(';')
        var i = 0
        while (i + 1 < parts.size) {
            val idx = parts[i].trim().toIntOrNull()
            val spec = parts[i + 1].trim()
            if (idx != null && idx in 0..255) {
                if (spec == "?") {
                    val color = decode256Color(idx)
                    val reply = "\u001b]4;$idx;${formatOscRgb(color)}$terminator"
                    onResponseNeeded?.invoke(reply.toByteArray(Charsets.UTF_8))
                } else {
                    val parsed = parseOscColorSpec(spec)
                    if (parsed != null) {
                        buffer.dynamicPaletteOverrides[idx] = parsed
                        buffer.markAllDirty()
                    }
                }
            }
            i += 2
        }
    }

    private fun handleOscDynamicColors(startCommand: Int, payload: String, terminator: String) {
        val parts = payload.split(';')
        for (offset in parts.indices) {
            val code = startCommand + offset
            if (code !in 10..12) break
            val spec = parts[offset].trim()
            if (spec.isEmpty()) continue
            if (spec == "?") {
                val color = when (code) {
                    10 -> buffer.dynamicFgOverride ?: theme.foreground
                    11 -> buffer.dynamicBgOverride ?: theme.background
                    12 -> buffer.dynamicCursorOverride ?: theme.cursor
                    else -> theme.foreground
                }
                val reply = "\u001b]$code;${formatOscRgb(color)}$terminator"
                onResponseNeeded?.invoke(reply.toByteArray(Charsets.UTF_8))
            } else {
                val parsed = parseOscColorSpec(spec)
                if (parsed != null) {
                    when (code) {
                        10 -> buffer.dynamicFgOverride = parsed
                        11 -> buffer.dynamicBgOverride = parsed
                        12 -> buffer.dynamicCursorOverride = parsed
                    }
                    buffer.markAllDirty()
                }
            }
        }
    }

    private fun handleOsc104Reset(payload: String) {
        if (payload.isBlank()) {
            buffer.resetDynamicPalette(null)
            return
        }
        for (part in payload.split(';')) {
            val idx = part.trim().toIntOrNull()
            if (idx != null && idx in 0..255) {
                buffer.resetDynamicPalette(idx)
            }
        }
    }

    private fun resetSgr() {
        currentFg = null
        currentBg = null
        currentUnderlineColor = null
        isBold = false
        isDim = false
        isItalic = false
        isUnderline = false
        isDoubleUnderline = false
        isUndercurl = false
        isDottedUnderline = false
        isDashedUnderline = false
        isOverline = false
        isStrikethrough = false
        isInverse = false
        isBlink = false
        isConcealed = false
        cachedFgArgb = 0
        cachedBgArgb = 0
        cachedUnderlineArgb = 0
        cachedStyleFlags = 0
    }

    private fun handleOsc(c: Char) {
        if (c == '\u0007' || c == '\u001b') {
            val terminator = if (c == '\u0007') "\u0007" else "\u001b\\"
            executeOsc(oscBuffer.toString(), terminator)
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

    private fun executeOsc(data: String, terminator: String = "\u001b\\") {
        val semiIdx = data.indexOf(';')
        val commandStr = if (semiIdx >= 0) data.substring(0, semiIdx) else data
        val command = commandStr.trim().toIntOrNull() ?: return
        val payload = if (semiIdx >= 0) data.substring(semiIdx + 1) else ""

        when (command) {
            0, 2 -> {
                val sanitizedTitle = TerminalOscState.sanitizeTabTitle(payload)
                buffer.oscState.setTabTitle9(sanitizedTitle)
                onTitleChanged?.invoke(sanitizedTitle)
            }
            4 -> handleOsc4Palette(payload, terminator)
            7 -> {
                val cleanPath = if (payload.startsWith("file://")) {
                    val afterScheme = payload.substring(7)
                    val slashIdx = afterScheme.indexOf('/')
                    if (slashIdx != -1) afterScheme.substring(slashIdx) else "/"
                } else {
                    payload
                }
                buffer.oscState.setCurrentDir1337(cleanPath)
                onCwdChanged?.invoke(cleanPath)
            }
            8 -> {
                // OSC 8: ESC ] 8 ; params ; URI ST (Per-cell Hyperlink; never emits a notification)
                val secondSemi = payload.indexOf(';')
                if (secondSemi != -1) {
                    val params = payload.substring(0, secondSemi)
                    val uri = payload.substring(secondSemi + 1)
                    buffer.setHyperlink(params, uri)
                } else {
                    buffer.clearActiveHyperlink()
                }
            }
            9 -> handleOsc9(payload)
            10, 11, 12 -> handleOscDynamicColors(command, payload, terminator)
            52 -> handleOsc52(payload)
            88 -> handleOsc88(payload)
            99 -> handleOsc99(payload)
            104 -> handleOsc104Reset(payload)
            110 -> {
                buffer.dynamicFgOverride = null
                buffer.markAllDirty()
            }
            111 -> {
                buffer.dynamicBgOverride = null
                buffer.markAllDirty()
            }
            112 -> {
                buffer.dynamicCursorOverride = null
                buffer.markAllDirty()
            }
            133 -> handleOsc133(payload)
            633 -> handleOsc633(payload)
            777 -> handleOsc777(payload)
            1337 -> handleOsc1337(payload)
            3008 -> handleOsc3008(payload)
            7501 -> handleOsc7501(payload, terminator)
            21337 -> handleOsc21337(payload)
        }
    }

    private fun handleOsc9(payload: String) {
        val policy = buffer.oscState.osc9PolicyConfig
        when (val parsed = TerminalOscState.parseOsc9Payload(payload)) {
            is ParsedOsc9.DesktopNotification -> {
                if (policy.desktopNotification == OscCommandPolicy.IGNORE ||
                    policy.desktopNotification == OscCommandPolicy.BLOCKED
                ) {
                    return
                }
                val msg = parsed.message
                if (msg.isNotEmpty() && buffer.oscState.shouldDispatchOsc9Notification(msg)) {
                    onOscNotification?.invoke(
                        9,
                        "Terminal Alert (OSC 9)",
                        msg,
                        null,
                        null
                    )
                }
            }
            is ParsedOsc9.ConEmuCommand -> {
                when (parsed.subcommand) {
                    1 -> {
                        // 9;1;ms — Sleep (clamped 0..10000 ms; never Thread.sleep inside parser)
                        val ms = parsed.args.firstOrNull()?.trim()?.toIntOrNull()
                            ?.coerceIn(0, TerminalOscState.MAX_OSC9_SLEEP_MS) ?: 0
                        if (policy.sleep9_1 == OscCommandPolicy.ALLOW || policy.sleep9_1 == OscCommandPolicy.ASK) {
                            buffer.oscState.requestSleep9(
                                durationMs = ms,
                                requiresConfirmation = (policy.sleep9_1 == OscCommandPolicy.ASK)
                            )
                        }
                    }
                    2 -> {
                        // 9;2;"text" — In-app Message Box (queued & limited; falls back to notification if backgrounded)
                        if (policy.messageBox9_2 == OscCommandPolicy.IGNORE ||
                            policy.messageBox9_2 == OscCommandPolicy.BLOCKED
                        ) {
                            return
                        }
                        val req = buffer.oscState.enqueueMessageBox9(parsed.args.firstOrNull().orEmpty())
                        if (req != null && !isAppInForeground()) {
                            onOscNotification?.invoke(
                                9,
                                "Terminal Message (OSC 9;2)",
                                req.text,
                                null,
                                null
                            )
                        }
                    }
                    3 -> {
                        // 9;3;"text" — Tab Title (shares sanitization & length cap with OSC 0/2; empty restores default)
                        if (policy.tabTitle9_3 == OscCommandPolicy.IGNORE ||
                            policy.tabTitle9_3 == OscCommandPolicy.BLOCKED
                        ) {
                            return
                        }
                        val sanitizedTitle = TerminalOscState.sanitizeTabTitle(parsed.args.firstOrNull().orEmpty())
                        buffer.oscState.setTabTitle9(sanitizedTitle)
                        onTitleChanged?.invoke(sanitizedTitle)
                    }
                    4 -> {
                        // 9;4;state;pct — Progress (accepts bare 9;4, states 0..4, clamps 0..100, ignores pct for 0 & 3)
                        if (policy.progress9_4 == OscCommandPolicy.IGNORE ||
                            policy.progress9_4 == OscCommandPolicy.BLOCKED
                        ) {
                            return
                        }
                        if (parsed.args.isEmpty()) {
                            buffer.oscState.updateProgress9(Osc9ProgressMode.HIDDEN, 0)
                            return
                        }
                        val stateCode = parsed.args.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
                        val mode = Osc9ProgressMode.fromCodeOrNull(stateCode) ?: Osc9ProgressMode.HIDDEN
                        val rawPct = parsed.args.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
                        val effectivePct = if (mode == Osc9ProgressMode.HIDDEN || mode == Osc9ProgressMode.INDETERMINATE) {
                            0
                        } else {
                            rawPct.coerceIn(0, 100)
                        }
                        buffer.oscState.updateProgress9(mode, effectivePct)
                    }
                    5 -> {
                        // 9;5 — Wait for a key (non-blocking banner)
                        if (policy.waitKey9_5 == OscCommandPolicy.IGNORE ||
                            policy.waitKey9_5 == OscCommandPolicy.BLOCKED
                        ) {
                            return
                        }
                        buffer.oscState.setWaitKey9(
                            active = true,
                            message = "Press Enter, Space or Esc to continue"
                        )
                    }
                    6 -> {
                        // 9;6;"macro" — Run a saved macro (opt-in only, with user confirmation; never executes arbitrary text)
                        if (policy.runMacro9_6 == OscCommandPolicy.IGNORE ||
                            policy.runMacro9_6 == OscCommandPolicy.BLOCKED
                        ) {
                            return
                        }
                        val macroName = parsed.args.firstOrNull().orEmpty().trim()
                        if (macroName.isNotEmpty()) {
                            val optInMacroId = onRemoteMacroLookup?.invoke(macroName)
                            if (optInMacroId != null) {
                                buffer.oscState.requestMacro9_6(macroName = macroName, macroId = optInMacroId)
                            }
                        }
                    }
                    7 -> {
                        // 9;7;"cmd" — Run a process: ALWAYS BLOCKED. Never runs locally or remotely; records "blocked".
                        buffer.oscState.recordBlockedCommand9_7(parsed.args.firstOrNull().orEmpty())
                    }
                    8 -> {
                        // 9;8;"var" — Environment variable: ALWAYS IGNORED. Never reads app environment.
                    }
                    9 -> {
                        // 9;9;"path" — Working directory (same state update as OSC 7; never notifies)
                        if (policy.cwd9_9 == OscCommandPolicy.IGNORE ||
                            policy.cwd9_9 == OscCommandPolicy.BLOCKED
                        ) {
                            return
                        }
                        val path = parsed.args.firstOrNull().orEmpty().trim()
                        if (TerminalOscState.isValidOsc9Path(path)) {
                            buffer.oscState.setCurrentDir1337(path)
                            onCwdChanged?.invoke(path)
                        }
                    }
                    10 -> {
                        // 9;10;mode — xterm emulation (documented modes 0..2 accepted as no-op; unknown ignored)
                        if (policy.xtermEmulation9_10 == OscCommandPolicy.IGNORE ||
                            policy.xtermEmulation9_10 == OscCommandPolicy.BLOCKED
                        ) {
                            return
                        }
                        val mode = parsed.args.firstOrNull()?.trim()?.toIntOrNull()
                        if (mode != null && mode in 0..2) {
                            buffer.oscState.setXtermEmulationMode9_10(mode)
                        }
                    }
                    11 -> {
                        // 9;11;"text" — Comment: silently ignored (no notification, no transcript noise)
                    }
                    12 -> {
                        // 9;12 — Prompt start: same as OSC 133;A, deduplicated on the same row
                        if (policy.promptStart9_12 == OscCommandPolicy.IGNORE ||
                            policy.promptStart9_12 == OscCommandPolicy.BLOCKED
                        ) {
                            return
                        }
                        buffer.oscState.onOsc133PromptStart(buffer.currentAbsoluteRow())
                    }
                }
            }
        }
    }

    private fun handleOsc52(payload: String) {
        // OSC 52 ; <selection-targets> ; <base64-payload | ? | !> ST
        val secondSemi = payload.indexOf(';')
        val target = if (secondSemi != -1) payload.substring(0, secondSemi).trim().ifEmpty { "c" } else "c"
        val rawData = if (secondSemi != -1) payload.substring(secondSemi + 1).trim() else payload.trim()

        when {
            rawData == "?" -> {
                // Remote clipboard read request -> queue user confirmation prompt
                buffer.oscState.requestOsc52ClipboardRead(target)
            }
            rawData == "!" || (secondSemi != -1 && rawData.isEmpty()) -> {
                // Explicit clipboard clear
                onOscNotification?.invoke(
                    52,
                    "Clipboard Cleared (OSC 52)",
                    "Remote session cleared clipboard ($target)",
                    null,
                    ""
                )
            }
            rawData.isNotEmpty() -> {
                val decoded = TerminalOscState.decodeBase64OrPlain(rawData)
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
    }

    private fun handleOsc88(payload: String) {
        // OSC 88: https://github.com/Otty-sh/osc-88/blob/main/SPEC.md
        // Wire formats:
        //   OSC 88 ; query ST -> reply: ESC ] 88 ; supported ; v=1 ESC \
        //   OSC 88 ; arm ; cmd=<b64> ; cwd=<b64> ; id=<id> ; label=<b64> ; ttl=<sec> ST
        //   OSC 88 ; clear [; id=<id>] ST
        val parts = payload.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return
        val action = parts[0].lowercase()
        val kv = mutableMapOf<String, String>()
        for (i in 1 until parts.size) {
            val eqIdx = parts[i].indexOf('=')
            if (eqIdx > 0) {
                val k = parts[i].substring(0, eqIdx).trim().lowercase()
                val v = parts[i].substring(eqIdx + 1).trim()
                kv[k] = v
            }
        }

        when (action) {
            "query", "?" -> {
                onResponseNeeded?.invoke("\u001b]88;supported;v=1\u001b\\".toByteArray(Charsets.UTF_8))
            }
            "clear", "disarm" -> {
                buffer.oscState.clearResume88(kv["id"])
            }
            "arm", "set" -> {
                val rawCmd = kv["cmd"] ?: kv["command"] ?: return
                val decodedCmd = TerminalOscState.decodeBase64OrPlain(rawCmd)
                if (decodedCmd.isBlank()) return
                val decodedCwd = kv["cwd"]?.let { TerminalOscState.decodeBase64OrPlain(it) }
                val decodedLabel = kv["label"]?.let { TerminalOscState.decodeBase64OrPlain(it) }
                val ttl = kv["ttl"]?.toLongOrNull()
                val id = kv["id"] ?: "default"
                buffer.oscState.armResume88(
                    Osc88ResumeSpec(
                        id = id,
                        command = decodedCmd,
                        cwd = decodedCwd?.takeIf { it.isNotBlank() },
                        label = decodedLabel?.takeIf { it.isNotBlank() },
                        ttlSeconds = ttl
                    )
                )
            }
        }
    }

    private fun handleOsc99(payload: String) {
        // OSC 99 ; <metadata> ; <payload> ST (Kitty Notification Protocol)
        // Spec: https://sw.kovidgoyal.net/kitty/kittens/notify/
        val secondSemi = payload.indexOf(';')
        val metaPart = if (secondSemi != -1) payload.substring(0, secondSemi) else payload
        val rawBody = if (secondSemi != -1) payload.substring(secondSemi + 1) else ""

        var id = "default"
        var done = true
        var payloadType = "title"
        var hasExplicitPayloadType = false
        var isBase64 = false
        var urgency: Int? = null
        var occasion: String? = null
        var hasExplicitActions = false
        val actions = mutableSetOf("focus")

        if (metaPart.isNotBlank()) {
            val tokens = metaPart.split(':')
            for (token in tokens) {
                val eqIdx = token.indexOf('=')
                if (eqIdx <= 0) continue
                val k = token.substring(0, eqIdx).trim()
                val v = token.substring(eqIdx + 1).trim()
                when (k) {
                    "i" -> id = v.ifBlank { "default" }
                    "d" -> done = (v != "0")
                    "p" -> {
                        hasExplicitPayloadType = true
                        payloadType = v.lowercase()
                    }
                    "e" -> isBase64 = (v == "1")
                    "u" -> urgency = v.toIntOrNull()?.coerceIn(0, 2)
                    "o" -> occasion = v.lowercase()
                    "a" -> {
                        hasExplicitActions = true
                        for (act in v.split(',')) {
                            val trimmedAct = act.trim().lowercase()
                            when {
                                trimmedAct.startsWith("-") -> actions.remove(trimmedAct.removePrefix("-"))
                                trimmedAct.isNotEmpty() -> actions.add(trimmedAct)
                            }
                        }
                    }
                }
            }
        }

        when (payloadType) {
            "?" -> {
                val reply = "\u001b]99;i=$id:p=?;p=title,body,close,alive:a=focus,report:o=always,unfocused,invisible:u=0,1,2\u001b\\"
                onResponseNeeded?.invoke(reply.toByteArray(Charsets.UTF_8))
                return
            }
            "alive" -> {
                val aliveIds = buffer.oscState.snapshot.value.activeOsc99Notifications.keys.joinToString(",")
                val reply = "\u001b]99;i=$id:p=alive;$aliveIds\u001b\\"
                onResponseNeeded?.invoke(reply.toByteArray(Charsets.UTF_8))
                return
            }
            "close" -> {
                val shouldReport = buffer.oscState.closeOsc99Notification(id)
                if (shouldReport) {
                    onResponseNeeded?.invoke("\u001b]99;i=$id;closed\u001b\\".toByteArray(Charsets.UTF_8))
                }
                return
            }
        }

        val completedDraft = buffer.oscState.processOsc99Chunk(
            id = id,
            done = done || !hasExplicitPayloadType,
            payloadType = payloadType,
            encodedBase64 = isBase64,
            urgency = urgency,
            actions = if (hasExplicitActions) actions else null,
            occasion = occasion,
            rawPayload = rawBody
        )

        if (completedDraft != null) {
            val titleStr = completedDraft.titleBuilder.toString().trim()
            val bodyStr = completedDraft.bodyBuilder.toString().trim()
            val effectiveTitle = titleStr.ifEmpty { "Kitty Notification (OSC 99)" }
            val effectiveBody = bodyStr.ifEmpty { titleStr }
            if (effectiveBody.isNotEmpty()) {
                onOscNotification?.invoke(
                    99,
                    effectiveTitle,
                    effectiveBody,
                    null,
                    null
                )
            }
            if (completedDraft.actions.contains("report")) {
                // Acknowledge delivery / activation capability to the remote kitten
                onResponseNeeded?.invoke("\u001b]99;i=${completedDraft.id};\u001b\\".toByteArray(Charsets.UTF_8))
            }
        }
    }

    private fun handleOsc133(payload: String) {
        // OSC 133 ; A [;k=...;redraw=1] | B | C [;cmdline=...;cmdline_url=...] | D [;exitCode] | P [;k=v] ST
        val parts = payload.split(';')
        val marker = parts.firstOrNull()?.trim()?.uppercase() ?: return
        when (marker) {
            "A" -> {
                var promptKind: String? = null
                var redraw = false
                for (i in 1 until parts.size) {
                    val part = parts[i].trim()
                    val eq = part.indexOf('=')
                    if (eq > 0) {
                        val k = part.substring(0, eq).trim().lowercase()
                        val v = part.substring(eq + 1).trim()
                        when (k) {
                            "k" -> promptKind = v
                            "redraw" -> redraw = (v == "1")
                        }
                    }
                }
                buffer.oscState.onCommandPromptStart(
                    absRow = buffer.currentAbsoluteRowLong(),
                    promptKind = promptKind,
                    redraw = redraw
                )
            }
            "B" -> {
                buffer.oscState.onCommandInputStart(buffer.currentAbsoluteRowLong())
            }
            "C" -> {
                var cmdline: String? = null
                for (i in 1 until parts.size) {
                    val part = parts[i].trim()
                    val eq = part.indexOf('=')
                    if (eq > 0) {
                        val k = part.substring(0, eq).trim().lowercase()
                        val v = part.substring(eq + 1).trim()
                        when (k) {
                            "cmdline_url", "cmdline" -> {
                                val decoded = try {
                                    java.net.URLDecoder.decode(v, "UTF-8")
                                } catch (_: Exception) {
                                    v
                                }
                                if (cmdline == null) cmdline = decoded
                            }
                        }
                    }
                }
                buffer.oscState.onCommandOutputStart(buffer.currentAbsoluteRowLong(), cmdline)
            }
            "D" -> {
                val exitCodePart = parts.getOrNull(1)?.trim()
                val exitCode = if (!exitCodePart.isNullOrEmpty()) {
                    exitCodePart.toIntOrNull()
                } else {
                    null
                }
                val durationMs = buffer.oscState.onCommandExecutionFinished(buffer.currentAbsoluteRowLong(), exitCode)
                if (exitCode != null && ((durationMs != null && durationMs >= 5000L) || (exitCode != 0 && (durationMs ?: 0L) >= 1500L))) {
                    val sec = ((durationMs ?: 0L) / 1000L).coerceAtLeast(1L)
                    val statusLabel = if (exitCode == 0) "Completed (${sec}s)" else "Failed (exit $exitCode, ${sec}s)"
                    onOscNotification?.invoke(
                        133,
                        "Command $statusLabel",
                        "Shell command finished with exit code $exitCode after ${sec}s.",
                        null,
                        null
                    )
                }
            }
            "P" -> {
                for (i in 1 until parts.size) {
                    buffer.oscState.setLastBlockPromptProperty(parts[i].trim())
                }
            }
        }
    }

    private fun handleOsc633(payload: String) {
        // OSC 633 ; A | B | C | D [; exitCode] | E ; cmdline | P ; k=v ST (VS Code Shell Integration)
        val parts = payload.split(';', limit = 3)
        val marker = parts.firstOrNull()?.trim()?.uppercase() ?: return
        when (marker) {
            "A" -> buffer.oscState.onCommandPromptStart(buffer.currentAbsoluteRowLong())
            "B" -> buffer.oscState.onCommandInputStart(buffer.currentAbsoluteRowLong())
            "C" -> buffer.oscState.onCommandOutputStart(buffer.currentAbsoluteRowLong())
            "D" -> {
                val codeStr = parts.getOrNull(1)?.trim()
                val exitCode = if (!codeStr.isNullOrEmpty()) codeStr.toIntOrNull() else null
                buffer.oscState.onCommandExecutionFinished(buffer.currentAbsoluteRowLong(), exitCode)
            }
            "E" -> {
                val cmd = if (parts.size >= 2) {
                    if (parts.size >= 3) parts[1] + ";" + parts[2] else parts[1]
                } else {
                    ""
                }
                buffer.oscState.setLastBlockCommandLine(cmd.trim())
            }
            "P" -> {
                for (i in 1 until parts.size) {
                    buffer.oscState.setLastBlockPromptProperty(parts[i].trim())
                }
            }
        }
    }

    private fun handleOsc777(payload: String) {
        // OSC 777: ESC ] 777 ; notify ; <title> ; <body> ST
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

    private fun handleOsc1337(payload: String) {
        // iTerm2 proprietary escape codes: https://iterm2.com/documentation-escape-codes.html
        val trimmed = payload.trim()
        val firstPart = trimmed.substringBefore(';')
        val eqIdx = firstPart.indexOf('=')
        val key = if (eqIdx != -1) firstPart.substring(0, eqIdx).trim() else firstPart.trim()
        val value = if (eqIdx != -1) firstPart.substring(eqIdx + 1).trim() else ""

        when {
            key.equals("SetUserVar", ignoreCase = true) -> {
                val varEq = value.indexOf('=')
                if (varEq > 0) {
                    val varName = value.substring(0, varEq).trim()
                    val varB64 = value.substring(varEq + 1).trim()
                    val decoded = TerminalOscState.decodeBase64OrPlain(varB64)
                    buffer.oscState.setUserVar1337(varName, decoded)
                }
            }
            key.equals("CurrentDir", ignoreCase = true) -> {
                if (value.isNotEmpty()) {
                    buffer.oscState.setCurrentDir1337(value)
                    onCwdChanged?.invoke(value)
                }
            }
            key.equals("RemoteHost", ignoreCase = true) -> {
                if (value.isNotEmpty()) {
                    val atIdx = value.indexOf('@')
                    if (atIdx > 0) {
                        val user = value.substring(0, atIdx)
                        val host = value.substring(atIdx + 1)
                        buffer.oscState.setRemoteHost1337(user, host)
                    } else {
                        buffer.oscState.setRemoteHost1337(null, value)
                    }
                }
            }
            key.equals("SetBadgeFormat", ignoreCase = true) -> {
                val decoded = TerminalOscState.decodeBase64OrPlain(value)
                buffer.oscState.setBadgeFormat1337(decoded)
            }
            key.equals("SetMark", ignoreCase = true) -> {
                val markCount = buffer.oscState.snapshot.value.marks.size + 1
                buffer.oscState.addMark1337(buffer.currentAbsoluteRow(), "Mark #$markCount")
            }
            key.equals("ClearScrollback", ignoreCase = true) -> {
                buffer.clearScrollback()
            }
            key.equals("CopyToClipboard", ignoreCase = true) -> {
                buffer.oscState.startClipboardCapture1337(value)
            }
            key.equals("EndCopy", ignoreCase = true) -> {
                val captured = buffer.oscState.finishClipboardCapture1337()
                if (captured != null && captured.second.isNotEmpty()) {
                    onOscNotification?.invoke(
                        52,
                        "Clipboard Updated (OSC 1337)",
                        captured.second.take(240),
                        null,
                        captured.second
                    )
                }
            }
            key.equals("ReportCellSize", ignoreCase = true) -> {
                val h = java.lang.String.format(java.util.Locale.US, "%.1f", buffer.cellHeightPx)
                val w = java.lang.String.format(java.util.Locale.US, "%.1f", buffer.cellWidthPx)
                onResponseNeeded?.invoke("\u001b]1337;ReportCellSize=$h;$w\u001b\\".toByteArray(Charsets.UTF_8))
            }
            key.equals("RequestAttention", ignoreCase = true) || key.equals("StealFocus", ignoreCase = true) -> {
                val enabled = value.isEmpty() ||
                    value.equals("yes", ignoreCase = true) ||
                    value.equals("true", ignoreCase = true) ||
                    value.equals("fireworks", ignoreCase = true) ||
                    value == "1"
                buffer.oscState.setAttentionRequested1337(enabled)
                if (enabled) {
                    onOscNotification?.invoke(
                        1337,
                        "Session Requests Attention",
                        "Remote session requested attention (${key.ifEmpty { "OSC 1337" }})",
                        null,
                        null
                    )
                }
            }
        }
    }

    private fun handleOsc3008(payload: String) {
        // UAPI Group Hierarchical Context Signalling (OSC 3008 / systemd)
        // Spec: https://uapi-group.org/specifications/specs/osc_context/
        // Format: OSC 3008 ; start=<id>|end=<id> [;key=value]... ST
        val kv = mutableMapOf<String, String>()
        for (segment in payload.split(';')) {
            val eqIdx = segment.indexOf('=')
            if (eqIdx > 0) {
                val k = segment.substring(0, eqIdx).trim().lowercase()
                val v = segment.substring(eqIdx + 1).trim()
                kv[k] = v
            }
        }
        val startId = kv["start"]
        val endId = kv["end"]
        when {
            !startId.isNullOrBlank() -> {
                val entry = Osc3008ContextEntry(
                    id = startId,
                    type = kv["type"] ?: "subcontext",
                    user = kv["user"],
                    hostname = kv["hostname"],
                    cwd = kv["cwd"],
                    pid = kv["pid"],
                    machineId = kv["machineid"],
                    comm = kv["comm"] ?: kv["command"]
                )
                buffer.oscState.startContext3008(entry)
                if (entry.type.equals("command", ignoreCase = true) || !entry.comm.isNullOrBlank()) {
                    buffer.oscState.onCommandOutputStart(buffer.currentAbsoluteRowLong(), entry.comm)
                }
                if (!entry.cwd.isNullOrBlank()) {
                    onCwdChanged?.invoke(entry.cwd)
                }
            }
            !endId.isNullOrBlank() -> {
                val exitCodeStr = kv["exit"] ?: kv["status"]
                val exitCode = exitCodeStr?.toIntOrNull()
                buffer.oscState.onCommandExecutionFinished(buffer.currentAbsoluteRowLong(), exitCode)
                buffer.oscState.endContext3008(
                    id = endId,
                    exitCode = exitCodeStr,
                    status = kv["status"]
                )
            }
        }
    }

    private fun handleOsc7501(payload: String, terminator: String = "\u001b\\") {
        // Program Status Protocol (OSC 7501) v0.4 Spec Compliance
        // Spec: https://control-codes.page/proposals/osc-7501/ & https://www.superlogical.com/rex/docs/build/program-status
        if (payload.length > TerminalOscState.MAX_OSC7501_BODY_LENGTH) {
            return // Oversize body (>4096) is discarded, not truncated
        }

        val trimmed = payload.trim()
        if (trimmed.isEmpty()) return

        if (trimmed == "?") {
            // Support query (?): ended with the same terminator (BEL or ST) as query, sent before DA1 reply
            val reply = "\u001b]7501;?:states=idle,working,done,blocked,error:kinds=permission,question,auth$terminator"
            onResponseNeeded?.invoke(reply.toByteArray(Charsets.UTF_8))
            return
        }

        // Split on ':' ONLY (do not split on ';' or accept a bare token as state)
        val tokens = trimmed.split(':')
        val kv = mutableMapOf<String, String>()
        for (token in tokens) {
            if (token.isEmpty()) continue
            val eqIdx = token.indexOf('=')
            if (eqIdx <= 0) {
                // Malformed pair without '=' or missing key is skipped
                continue
            }
            val key = token.substring(0, eqIdx)
            if (key.length > TerminalOscState.MAX_OSC7501_KEY_LENGTH) {
                // Key length violation discards the whole report
                return
            }
            val value = token.substring(eqIdx + 1)
            // Last duplicate wins
            kv[key.lowercase()] = value
        }

        val rawState = kv["state"] ?: return // Missing state discards report
        val isClear = rawState.equals("clear", ignoreCase = true)
        val parsedState = if (isClear) null else (Osc7501State.fromWire(rawState) ?: return) // Unknown state discards report

        val rawId = kv["id"] ?: ""
        if (!TerminalOscState.isValidOsc7501Id(rawId)) {
            // Invalid id discards the report and leaves existing records untouched (including state=clear with bad id)
            return
        }

        if (isClear) {
            buffer.oscState.update7501Task(
                id = rawId,
                stateStr = "clear",
                kind = null,
                progress = null,
                app = null,
                title = null,
                message = null
            )
            return
        }

        // Validate app: plain [A-Za-z0-9_.+-], length <= 32
        val rawApp = kv["app"]
        val validApp = if (rawApp != null) {
            if (!TerminalOscState.isValidOsc7501App(rawApp)) {
                return // Invalid app discards the whole report
            }
            rawApp
        } else {
            null
        }

        // Validate title: base64 with optional padding, max 256 b64 chars or 192 decoded chars, no control chars
        val rawTitle = kv["title"]
        val validTitle = if (rawTitle != null) {
            val decoded = TerminalOscState.decodeOsc7501Base64(
                raw = rawTitle,
                maxB64Len = TerminalOscState.MAX_OSC7501_TITLE_B64_LENGTH,
                maxDecodedChars = TerminalOscState.MAX_OSC7501_TITLE_DECODED_LENGTH
            ) ?: return // Invalid base64 or control chars discards the whole report
            decoded
        } else {
            null
        }

        // Validate msg: base64 with optional padding, max 2732 b64 chars or 2048 decoded chars, no control chars
        val rawMsg = kv["msg"] ?: kv["message"]
        val validMsg = if (rawMsg != null) {
            val decoded = TerminalOscState.decodeOsc7501Base64(
                raw = rawMsg,
                maxB64Len = TerminalOscState.MAX_OSC7501_MSG_B64_LENGTH,
                maxDecodedChars = TerminalOscState.MAX_OSC7501_MSG_DECODED_LENGTH
            ) ?: return // Invalid base64 or control chars discards the whole report
            decoded
        } else {
            null
        }

        // kind: read ONLY with state == BLOCKED and ONLY as "permission", "question", or "auth", otherwise null
        val rawKind = kv["kind"]
        val validKind = if (parsedState == Osc7501State.BLOCKED && (rawKind == "permission" || rawKind == "question" || rawKind == "auth")) {
            rawKind
        } else {
            null
        }

        // progress: read ONLY with state == WORKING or BLOCKED, as unsigned whole number 0..100 ([0-9]+ only)
        val rawProgress = kv["progress"]
        val validProgress = if ((parsedState == Osc7501State.WORKING || parsedState == Osc7501State.BLOCKED) && rawProgress != null) {
            if (rawProgress.matches(Regex("^[0-9]+$"))) {
                val pInt = rawProgress.toIntOrNull()
                if (pInt != null && pInt in 0..100) pInt else null
            } else {
                null
            }
        } else {
            null
        }

        val (updated, shouldNotify) = buffer.oscState.update7501Task(
            id = rawId,
            stateStr = rawState,
            kind = validKind,
            progress = validProgress,
            app = validApp,
            title = validTitle,
            message = validMsg
        )

        if (updated != null && shouldNotify) {
            val appPrefix = updated.app?.let { "[$it] " } ?: ""
            val stateLabel = when (updated.state) {
                Osc7501State.BLOCKED -> "Input Needed${updated.kind?.let { " ($it)" } ?: ""}"
                Osc7501State.ERROR -> "Task Error"
                Osc7501State.DONE -> "Task Completed"
                else -> updated.state.wireName
            }
            val notifTitle = updated.title ?: "$appPrefix$stateLabel"
            val notifBody = updated.message ?: "$appPrefix$stateLabel${if (updated.id.isNotEmpty()) " (task: ${updated.id})" else ""}"
            onOscNotification?.invoke(
                7501,
                notifTitle,
                notifBody,
                null,
                null
            )
        }
    }

    private fun handleOsc21337(payload: String) {
        // iTerm2 Status Bar protocol (OSC 21337)
        // Spec: https://control-codes.page/osc/iterm2-status/
        // Format: OSC 21337 ; status=<text> ; indicator=<color> ; status-color=<color> ; detail=<text> ST
        var status: String? = null
        var indicator: String? = null
        var statusColor: String? = null
        var detail: String? = null

        val parts = payload.split(';')
        for (part in parts) {
            val eqIdx = part.indexOf('=')
            if (eqIdx > 0) {
                val k = part.substring(0, eqIdx).trim().lowercase()
                val v = part.substring(eqIdx + 1).trim()
                when (k) {
                    "status" -> status = v
                    "indicator" -> indicator = v
                    "status-color", "status_color" -> statusColor = v
                    "detail" -> detail = v
                }
            }
        }
        buffer.oscState.updateStatus21337(
            status = status,
            indicator = indicator,
            statusColor = statusColor,
            detail = detail
        )
    }

    private fun handleKittyGraphics(c: Char) {
        when {
            c == '\u001b' -> {
                if (!kittyCommandOverflow) transmitKittyCommand()
                kittyBuffer.setLength(0)
                state = State.STRING_TERMINATOR
            }
            kittyCommandOverflow -> Unit
            kittyBuffer.length >= MAX_KITTY_COMMAND_CHARS -> {
                kittyCommandOverflow = true
                kittyBuffer.clear()
                kittyBuffer.trimToSize()
                buffer.kittyGraphics.resetPendingTransmission()
            }
            else -> kittyBuffer.append(c)
        }
    }

    private fun transmitKittyCommand() {
        val previous = buffer.kittyGraphics.images()
        buffer.kittyGraphics.transmit(kittyBuffer.toString().removePrefix("G")) { control, payload ->
            decodeKittyImage(control, payload, buffer.cursorCol, buffer.cursorRow)
        }
        if (previous !== buffer.kittyGraphics.images()) buffer.markAllDirty()
    }
}

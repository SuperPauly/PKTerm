package com.example.kitty

import androidx.compose.ui.graphics.Color
import com.example.theme.RainglowTheme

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
        CSI,
        OSC,
        KITTY_GRAPHICS,
        STRING_TERMINATOR
    }

    private var state = State.NORMAL
    private val paramBuffer = StringBuilder()
    private val oscBuffer = StringBuilder()
    private val kittyBuffer = StringBuilder()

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

    fun processBytes(data: ByteArray, length: Int) {
        val text = String(data, 0, length, Charsets.UTF_8)
        processString(text)
    }

    fun processString(text: String) {
        for (i in text.indices) {
            val c = text[i]
            when (state) {
                State.NORMAL -> handleNormal(c)
                State.ESC -> handleEsc(c)
                State.CSI -> handleCsi(c)
                State.OSC -> handleOsc(c)
                State.KITTY_GRAPHICS -> handleKittyGraphics(c)
                State.STRING_TERMINATOR -> {
                    state = State.NORMAL
                }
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
                buffer.writeChar(
                    c = c,
                    fg = currentFg,
                    bg = currentBg,
                    bold = isBold,
                    italic = isItalic,
                    underline = isUnderline,
                    undercurl = isUndercurl,
                    strikethrough = isStrikethrough,
                    inverse = isInverse,
                    blink = isBlink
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
            '7' -> {
                buffer.saveCursor()
                state = State.NORMAL
            }
            '8' -> {
                buffer.restoreCursor()
                state = State.NORMAL
            }
            'M' -> {
                // Reverse index (scroll down / move up)
                if (buffer.cursorRow > 0) {
                    buffer.cursorRow--
                    buffer.markDirty(buffer.cursorRow)
                }
                state = State.NORMAL
            }
            '=' -> { // Application keypad
                state = State.NORMAL
            }
            '>' -> { // Normal keypad
                state = State.NORMAL
            }
            '\\' -> {
                state = State.NORMAL
            }
            else -> {
                // Unknown single ESC sequence
                state = State.NORMAL
            }
        }
    }

    private fun handleCsi(c: Char) {
        if ((c in '0'..'9') || c == ';' || c == '?' || c == ':' || c == '>' || c == '<' || c == '=') {
            paramBuffer.append(c)
        } else {
            // Execution character reached
            executeCsi(c, paramBuffer.toString())
            paramBuffer.setLength(0)
            state = State.NORMAL
        }
    }

    private fun executeCsi(cmd: Char, params: String) {
        val isPrivate = params.startsWith("?")
        val cleanParams = if (isPrivate) params.substring(1) else params
        val parts = cleanParams.split(";").mapNotNull { it.toIntOrNull() }

        when (cmd) {
            'm' -> handleSgr(cleanParams)
            'H', 'f' -> {
                val row = (parts.getOrNull(0) ?: 1) - 1
                val col = (parts.getOrNull(1) ?: 1) - 1
                buffer.cursorRow = row.coerceIn(0, buffer.rows - 1)
                buffer.cursorCol = col.coerceIn(0, buffer.cols - 1)
                buffer.markDirty(buffer.cursorRow)
            }
            'A' -> {
                val n = parts.getOrNull(0) ?: 1
                buffer.cursorRow = (buffer.cursorRow - n).coerceAtLeast(0)
                buffer.markDirty(buffer.cursorRow)
            }
            'B' -> {
                val n = parts.getOrNull(0) ?: 1
                buffer.cursorRow = (buffer.cursorRow + n).coerceAtMost(buffer.rows - 1)
                buffer.markDirty(buffer.cursorRow)
            }
            'C' -> {
                val n = parts.getOrNull(0) ?: 1
                buffer.cursorCol = (buffer.cursorCol + n).coerceAtMost(buffer.cols - 1)
            }
            'D' -> {
                val n = parts.getOrNull(0) ?: 1
                buffer.cursorCol = (buffer.cursorCol - n).coerceAtLeast(0)
            }
            'G' -> {
                val col = (parts.getOrNull(0) ?: 1) - 1
                buffer.cursorCol = col.coerceIn(0, buffer.cols - 1)
            }
            'd' -> {
                val row = (parts.getOrNull(0) ?: 1) - 1
                buffer.cursorRow = row.coerceIn(0, buffer.rows - 1)
                buffer.markDirty(buffer.cursorRow)
            }
            'J' -> {
                val mode = parts.getOrNull(0) ?: 0
                buffer.eraseScreen(mode)
            }
            'K' -> {
                val mode = parts.getOrNull(0) ?: 0
                buffer.eraseLine(mode)
            }
            's' -> buffer.saveCursor()
            'u' -> {
                // Kitty keyboard protocol progressive enhancement or restore cursor
                if (params.startsWith(">")) {
                    val flags = params.substring(1).toIntOrNull() ?: 0
                    buffer.keyboardState.pushFlags(flags)
                } else if (params.startsWith("<")) {
                    val count = params.substring(1).toIntOrNull() ?: 1
                    buffer.keyboardState.popFlags(count)
                } else if (params.startsWith("=")) {
                    val sub = params.substring(1).split(";")
                    val flags = sub.getOrNull(0)?.toIntOrNull() ?: 0
                    val mode = sub.getOrNull(1)?.toIntOrNull() ?: 1
                    buffer.keyboardState.setFlags(flags, mode)
                } else if (params.startsWith("?")) {
                    // Query kitty keyboard protocol flags
                    val response = "\u001b[?${buffer.keyboardState.currentFlags}u"
                    onResponseNeeded?.invoke(response.toByteArray(Charsets.UTF_8))
                } else {
                    buffer.restoreCursor()
                }
            }
            'h' -> {
                if (isPrivate) {
                    when (parts.getOrNull(0)) {
                        25 -> buffer.isCursorVisible = true
                        1049 -> buffer.setAlternateBuffer(true)
                    }
                }
            }
            'l' -> {
                if (isPrivate) {
                    when (parts.getOrNull(0)) {
                        25 -> buffer.isCursorVisible = false
                        1049 -> buffer.setAlternateBuffer(false)
                    }
                }
            }
            'q' -> {
                // Set cursor style CSI n SP q
                val style = parts.getOrNull(0) ?: 2
                buffer.cursorStyle = when (style) {
                    0, 1, 2 -> CursorStyle.BLOCK
                    3, 4 -> CursorStyle.UNDERLINE
                    5, 6 -> CursorStyle.BAR
                    else -> CursorStyle.BLOCK
                }
            }
        }
    }

    private fun handleSgr(paramStr: String) {
        if (paramStr.isEmpty()) {
            resetSgr()
            return
        }

        val tokens = paramStr.split(";").map { it.trim() }
        var idx = 0
        while (idx < tokens.size) {
            val token = tokens[idx]
            val code = token.toIntOrNull() ?: 0
            when (code) {
                0 -> resetSgr()
                1 -> isBold = true
                2 -> isBold = false
                3 -> isItalic = true
                4 -> {
                    // Underline or undercurl (e.g. 4:3)
                    if (token.contains(":3")) {
                        isUndercurl = true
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
                    if (idx + 1 < tokens.size && tokens[idx + 1] == "5") {
                        if (idx + 2 < tokens.size) {
                            val colorIdx = tokens[idx + 2].toIntOrNull() ?: 0
                            currentFg = decode256Color(colorIdx)
                            idx += 2
                        }
                    } else if (idx + 1 < tokens.size && tokens[idx + 1] == "2") {
                        if (idx + 4 < tokens.size) {
                            val r = tokens[idx + 2].toIntOrNull() ?: 0
                            val g = tokens[idx + 3].toIntOrNull() ?: 0
                            val b = tokens[idx + 4].toIntOrNull() ?: 0
                            currentFg = Color(r, g, b)
                            idx += 4
                        }
                    }
                }
                48 -> {
                    // Extended background: 48;5;n or 48;2;r;g;b
                    if (idx + 1 < tokens.size && tokens[idx + 1] == "5") {
                        if (idx + 2 < tokens.size) {
                            val colorIdx = tokens[idx + 2].toIntOrNull() ?: 0
                            currentBg = decode256Color(colorIdx)
                            idx += 2
                        }
                    } else if (idx + 1 < tokens.size && tokens[idx + 1] == "2") {
                        if (idx + 4 < tokens.size) {
                            val r = tokens[idx + 2].toIntOrNull() ?: 0
                            val g = tokens[idx + 3].toIntOrNull() ?: 0
                            val b = tokens[idx + 4].toIntOrNull() ?: 0
                            currentBg = Color(r, g, b)
                            idx += 4
                        }
                    }
                }
            }
            idx++
        }
    }

    private fun decode256Color(index: Int): Color {
        return when (index) {
            in 0..15 -> theme.getAnsiColor(index)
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
    }

    private fun handleOsc(c: Char) {
        if (c == '\u0007' || c == '\u001b') {
            executeOsc(oscBuffer.toString())
            oscBuffer.setLength(0)
            state = if (c == '\u001b') State.STRING_TERMINATOR else State.NORMAL
        } else {
            oscBuffer.append(c)
        }
    }

    private fun executeOsc(data: String) {
        val parts = data.split(";", limit = 2)
        val command = parts.getOrNull(0)?.toIntOrNull() ?: -1
        val payload = parts.getOrNull(1) ?: ""

        when (command) {
            0, 2 -> onTitleChanged?.invoke(payload)
            7 -> {
                // CWD reporting: e.g. file://hostname/path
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
            // End of Kitty Graphics APC sequence: ESC \
            val fullCmd = kittyBuffer.toString().removePrefix("G")
            val img = KittyGraphics.parseGraphicsCommand(fullCmd, buffer.cursorCol, buffer.cursorRow)
            if (img != null) {
                // Place image footprint in buffer
                val screen = if (buffer.isAlternateBuffer) buffer.cols else buffer.cols
                buffer.markAllDirty()
            }
            kittyBuffer.setLength(0)
            state = State.STRING_TERMINATOR
        } else {
            kittyBuffer.append(c)
        }
    }
}

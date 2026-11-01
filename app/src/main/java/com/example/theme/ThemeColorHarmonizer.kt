package com.example.theme

import androidx.compose.ui.graphics.toArgb
import com.example.kitty.PrimitiveTerminalRow
import com.example.kitty.TerminalBuffer

/**
 * Real-time terminal color harmonizer and theme remapper.
 *
 * Ensures that selecting any [RainglowTheme] (such as "Tron", "Tokyo Night", "Aztec", etc.)
 * immediately transforms both:
 * 1. Standard ANSI 16-color and default foreground/background terminal output, and
 * 2. Full-screen TUI applications (e.g., OpenCode, Claude Code, Codex, tmux, neovim, htop)
 *    that emit explicit 256-color or 24-bit TrueColor gray/white/dark-surface sequences.
 *
 * All draw-path methods operate purely on primitive [Int] ARGB values with zero heap allocations.
 */
class ThemeRenderPalette(val theme: RainglowTheme) {
    val bgArgb: Int = theme.background.toArgb()
    val fgArgb: Int = theme.foreground.toArgb()
    val cursorArgb: Int = theme.cursor.toArgb()
    val selectionArgb: Int = theme.selection.toArgb()
    val isDark: Boolean = theme.isDark

    val ansiArgb: IntArray = IntArray(16) { index ->
        theme.getAnsiColor(index).toArgb()
    }

    private val bgR = (bgArgb ushr 16) and 0xFF
    private val bgG = (bgArgb ushr 8) and 0xFF
    private val bgB = bgArgb and 0xFF
    private val bgLuma = (bgR * 77 + bgG * 150 + bgB * 29) ushr 8

    /**
     * Resolves a cell's background ARGB color against the active [RainglowTheme] in real time.
     */
    fun resolveCellBg(rawBgArgb: Int): Int {
        val opaque = rawBgArgb or -0x1000000
        if (opaque == bgArgb || opaque == selectionArgb) return opaque

        // Check if already an explicit chromatic ANSI color of the active theme
        for (i in 1..6) {
            if (opaque == ansiArgb[i] || opaque == ansiArgb[i + 8]) return opaque
        }

        val r = (opaque ushr 16) and 0xFF
        val g = (opaque ushr 8) and 0xFF
        val b = opaque and 0xFF
        val maxC = maxOf(r, maxOf(g, b))
        val minC = minOf(r, minOf(g, b))
        val chroma = maxC - minC
        val luma = (r * 77 + g * 150 + b * 29) ushr 8

        // Neutral / low-saturation TUI surface backgrounds (e.g., #000000..#383C4A in OpenCode / tmux)
        if (chroma <= 42) {
            if (isDark) {
                return when {
                    luma <= 28 -> bgArgb
                    luma <= 88 -> {
                        val t = ((luma - 24) * 255 / 64).coerceIn(28, 220)
                        blendArgb(bgArgb, selectionArgb, t)
                    }
                    else -> blendArgb(selectionArgb, opaque, 96)
                }
            } else {
                return when {
                    luma <= 35 || luma >= 215 -> bgArgb
                    luma in 36..110 -> {
                        val t = ((luma - 30) * 255 / 80).coerceIn(32, 200)
                        blendArgb(bgArgb, selectionArgb, t)
                    }
                    else -> blendArgb(bgArgb, selectionArgb, 128)
                }
            }
        }

        // Chromatic background (e.g., diff highlight, status bar pill, badge)
        val hueSlot = classifyAnsiHueSlot(r, g, b)
        val targetAnsi = ansiArgb[hueSlot]
        return if (isDark && luma < 95) {
            // Keep dark highlight backgrounds subtle against the theme background
            val tinted = blendArgb(targetAnsi, opaque, 96)
            blendArgb(bgArgb, tinted, 115)
        } else {
            blendArgb(opaque, targetAnsi, 150)
        }
    }

    /**
     * Resolves a cell's foreground ARGB color against the active [RainglowTheme] in real time.
     */
    fun resolveCellFg(rawFgArgb: Int): Int {
        val opaque = rawFgArgb or -0x1000000
        if (opaque == fgArgb || opaque == cursorArgb) return opaque

        // Check if already one of the active theme's 12 chromatic ANSI colors
        for (i in 1..6) {
            if (opaque == ansiArgb[i] || opaque == ansiArgb[i + 8]) return opaque
        }

        val r = (opaque ushr 16) and 0xFF
        val g = (opaque ushr 8) and 0xFF
        val b = opaque and 0xFF
        val maxC = maxOf(r, maxOf(g, b))
        val minC = minOf(r, minOf(g, b))
        val chroma = maxC - minC
        val luma = (r * 77 + g * 150 + b * 29) ushr 8

        // Achromatic / neutral text (white, light gray, mid gray, dark gray)
        // TUI apps like OpenCode, Claude Code, and tmux emit explicit white/gray SGR codes for body & muted text.
        if (chroma <= 38) {
            return when {
                luma >= 235 -> {
                    // Brightest white headings/highlights: carry the theme foreground with a slight bright pop
                    blendArgb(fgArgb, ansiArgb[15], 52)
                }
                luma >= 160 -> {
                    // Standard primary body text -> active theme foreground
                    fgArgb
                }
                luma >= 52 -> {
                    // Muted / secondary / thought / comment text -> interpolate between theme brightBlack and foreground
                    val t = ((luma - 52) * 255 / 108).coerceIn(55, 205)
                    val muted = blendArgb(ansiArgb[8], fgArgb, t)
                    ensureReadableContrast(muted)
                }
                else -> {
                    // Very dark foreground
                    if (isDark) ensureReadableContrast(ansiArgb[8]) else fgArgb
                }
            }
        }

        // Chromatic foreground (Red, Green, Yellow/Orange, Blue, Magenta/Purple, Cyan/Teal)
        val baseSlot = classifyAnsiHueSlot(r, g, b)
        val isBright = maxC >= 195 || luma >= 155
        val targetAnsi = if (isBright) ansiArgb[baseSlot + 8] else ansiArgb[baseSlot]
        val harmonized = blendArgb(opaque, targetAnsi, 196)
        return ensureReadableContrast(harmonized)
    }

    private fun ensureReadableContrast(colorArgb: Int): Int {
        val r = (colorArgb ushr 16) and 0xFF
        val g = (colorArgb ushr 8) and 0xFF
        val b = colorArgb and 0xFF
        val luma = (r * 77 + g * 150 + b * 29) ushr 8
        val diff = kotlin.math.abs(luma - bgLuma)
        if (diff >= 42) return colorArgb
        return blendArgb(colorArgb, fgArgb, 110)
    }

    companion object {
        /**
         * Classifies an RGB color (`chroma > 0`) into one of the 6 base ANSI hue indices:
         * 1 = Red, 2 = Green, 3 = Yellow, 4 = Blue, 5 = Magenta, 6 = Cyan.
         */
        fun classifyAnsiHueSlot(r: Int, g: Int, b: Int): Int {
            val maxC = maxOf(r, maxOf(g, b))
            val minC = minOf(r, minOf(g, b))
            val delta = maxC - minC
            if (delta <= 0) return 7

            // Compute hue in degrees [0, 360)
            val hueDeg = when (maxC) {
                r -> ((g - b) * 60 / delta + 360) % 360
                g -> ((b - r) * 60 / delta + 120)
                else -> ((r - g) * 60 / delta + 240)
            }

            return when (hueDeg) {
                in 0..24, in 335..360 -> 1   // Red
                in 25..72 -> 3               // Yellow / Orange / Amber
                in 73..162 -> 2              // Green
                in 163..206 -> 6             // Cyan / Teal
                in 207..268 -> 4             // Blue
                else -> 5                    // Magenta / Purple / Pink
            }
        }

        /**
         * Linearly interpolates between [fromArgb] and [toArgb] with weight [t] in `0..255`.
         */
        fun blendArgb(fromArgb: Int, toArgb: Int, t: Int): Int {
            val clampedT = t.coerceIn(0, 255)
            val invT = 255 - clampedT
            val r = (((fromArgb ushr 16) and 0xFF) * invT + ((toArgb ushr 16) and 0xFF) * clampedT) ushr 8
            val g = (((fromArgb ushr 8) and 0xFF) * invT + ((toArgb ushr 8) and 0xFF) * clampedT) ushr 8
            val b = ((fromArgb and 0xFF) * invT + (toArgb and 0xFF) * clampedT) ushr 8
            return -0x1000000 or (r shl 16) or (g shl 8) or b
        }

        /**
         * Remaps exact palette colors from [oldTheme] to [newTheme] inside [row] in-place.
         */
        fun remapRowPaletteInPlace(
            row: PrimitiveTerminalRow,
            oldTheme: RainglowTheme?,
            newTheme: RainglowTheme
        ) {
            if (oldTheme == null || oldTheme.id == newTheme.id) return
            val oldBg = oldTheme.background.toArgb()
            val oldFg = oldTheme.foreground.toArgb()
            val oldCur = oldTheme.cursor.toArgb()
            val oldSel = oldTheme.selection.toArgb()
            val newBg = newTheme.background.toArgb()
            val newFg = newTheme.foreground.toArgb()
            val newCur = newTheme.cursor.toArgb()
            val newSel = newTheme.selection.toArgb()

            val oldAnsi = IntArray(16) { oldTheme.getAnsiColor(it).toArgb() }
            val newAnsi = IntArray(16) { newTheme.getAnsiColor(it).toArgb() }

            fun remapColor(c: Int, isFg: Boolean): Int {
                if (c == 0) return 0
                val opaque = c or -0x1000000
                if (isFg && opaque == oldFg) return newFg
                if (!isFg && opaque == oldBg) return newBg
                if (opaque == oldFg) return newFg
                if (opaque == oldBg) return newBg
                if (opaque == oldCur) return newCur
                if (opaque == oldSel) return newSel
                for (i in 0 until 16) {
                    if (opaque == oldAnsi[i]) return newAnsi[i]
                }
                return c
            }

            val cap = row.capacity
            val fgArr = row.fgArgb
            val bgArr = row.bgArgb
            val ulArr = row.underlineArgb
            val flagsArr = row.styleFlags

            for (col in 0 until cap) {
                val flags = flagsArr[col]
                if ((flags and TerminalBuffer.STYLE_HAS_FG) != 0) {
                    fgArr[col] = remapColor(fgArr[col], isFg = true)
                }
                if ((flags and TerminalBuffer.STYLE_HAS_BG) != 0) {
                    bgArr[col] = remapColor(bgArr[col], isFg = false)
                }
                if ((flags and TerminalBuffer.STYLE_HAS_UNDERLINE_COLOR) != 0) {
                    ulArr[col] = remapColor(ulArr[col], isFg = true)
                }
            }
        }
    }
}

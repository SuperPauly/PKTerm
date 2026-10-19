package com.example.theme

import androidx.compose.ui.graphics.Color

data class RainglowTheme(
    val id: String,
    val name: String,
    val author: String = "Dayle Rees",
    val isDark: Boolean = true,
    val background: Color,
    val foreground: Color,
    val cursor: Color,
    val selection: Color,
    // 16 ANSI colors
    val ansiBlack: Color,
    val ansiRed: Color,
    val ansiGreen: Color,
    val ansiYellow: Color,
    val ansiBlue: Color,
    val ansiMagenta: Color,
    val ansiCyan: Color,
    val ansiWhite: Color,
    val ansiBrightBlack: Color,
    val ansiBrightRed: Color,
    val ansiBrightGreen: Color,
    val ansiBrightYellow: Color,
    val ansiBrightBlue: Color,
    val ansiBrightMagenta: Color,
    val ansiBrightCyan: Color,
    val ansiBrightWhite: Color
) {
    fun getAnsiColor(index: Int): Color {
        return when (index) {
            0 -> ansiBlack
            1 -> ansiRed
            2 -> ansiGreen
            3 -> ansiYellow
            4 -> ansiBlue
            5 -> ansiMagenta
            6 -> ansiCyan
            7 -> ansiWhite
            8 -> ansiBrightBlack
            9 -> ansiBrightRed
            10 -> ansiBrightGreen
            11 -> ansiBrightYellow
            12 -> ansiBrightBlue
            13 -> ansiBrightMagenta
            14 -> ansiBrightCyan
            15 -> ansiBrightWhite
            else -> foreground
        }
    }
}

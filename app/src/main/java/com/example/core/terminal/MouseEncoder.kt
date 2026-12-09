package com.example.core.terminal

object MouseEncoder {
    private const val PRINTABLE_OFFSET = 32
    private const val MAX_LEGACY_BYTE = 255
    private const val MAX_LEGACY_COORDINATE = MAX_LEGACY_BYTE - PRINTABLE_OFFSET
    private const val LEGACY_RELEASE = 3
    const val WHEEL_UP = 64
    const val WHEEL_DOWN = 65

    fun encodeSgrMouseEvent(buttonCode: Int, col1Based: Int, row1Based: Int, pressed: Boolean): String {
        val col = col1Based.coerceAtLeast(1)
        val row = row1Based.coerceAtLeast(1)
        val suffix = if (pressed) 'M' else 'm'
        return "\u001b[<$buttonCode;$col;$row$suffix"
    }

    fun encodeNormalMouseEvent(buttonCode: Int, col1Based: Int, row1Based: Int): String {
        val button = (PRINTABLE_OFFSET + buttonCode.coerceIn(0, MAX_LEGACY_COORDINATE)).toChar()
        val col = (PRINTABLE_OFFSET + col1Based.coerceIn(1, MAX_LEGACY_COORDINATE)).toChar()
        val row = (PRINTABLE_OFFSET + row1Based.coerceIn(1, MAX_LEGACY_COORDINATE)).toChar()
        return "\u001b[M$button$col$row"
    }

    fun encode(button: Int, col: Int, row: Int, sgr: Boolean, pressed: Boolean = true): String =
        if (sgr) {
            encodeSgrMouseEvent(button, col, row, pressed)
        } else {
            encodeNormalMouseEvent(if (pressed) button else LEGACY_RELEASE, col, row)
        }
}

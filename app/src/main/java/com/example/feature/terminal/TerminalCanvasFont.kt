package com.example.feature.terminal

import android.graphics.Typeface

/** Typography inputs shared by the terminal canvases, plus the pinch-zoom callback. */
internal data class TerminalCanvasFont(
    val fontSizeSp: Float,
    val typeface: Typeface,
    val lineSpacingMultiplier: Float,
    val invertScrollDirection: Boolean,
    val onFontSizeChanged: (Float) -> Unit,
)

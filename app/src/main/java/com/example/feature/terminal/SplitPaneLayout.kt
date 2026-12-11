package com.example.feature.terminal

enum class SplitPaneLayout {
    NONE,
    HORIZONTAL,
    VERTICAL
}

private const val WIDE_PANE_WIDTH_DP = 840f
private const val SHORT_PANE_HEIGHT_DP = 480f

internal fun resolveTerminalPaneLayout(layout: SplitPaneLayout, widthDp: Float, heightDp: Float): SplitPaneLayout =
    if (layout == SplitPaneLayout.VERTICAL && widthDp >= WIDE_PANE_WIDTH_DP && heightDp < SHORT_PANE_HEIGHT_DP) {
        SplitPaneLayout.HORIZONTAL
    } else {
        layout
    }

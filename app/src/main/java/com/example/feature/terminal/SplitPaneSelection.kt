package com.example.feature.terminal

internal data class SplitPaneSelection(val layout: SplitPaneLayout, val secondaryTabId: String?)

/** Cycles NONE -> HORIZONTAL -> VERTICAL -> NONE; [createSession] is the shortcut-only fallback when fewer than two tabs exist. */
internal fun cycleSplitPane(
    current: SplitPaneSelection,
    tabIds: List<String>,
    activeTabId: String?,
    createSession: (() -> String)? = null,
): SplitPaneSelection {
    if (createSession != null && tabIds.size < 2) return SplitPaneSelection(SplitPaneLayout.HORIZONTAL, createSession())
    val layout = when (current.layout) {
        SplitPaneLayout.NONE -> SplitPaneLayout.HORIZONTAL
        SplitPaneLayout.HORIZONTAL -> SplitPaneLayout.VERTICAL
        SplitPaneLayout.VERTICAL -> SplitPaneLayout.NONE
    }
    val secondary = current.secondaryTabId
        ?: if (layout != SplitPaneLayout.NONE) tabIds.firstOrNull { it != activeTabId } else null
    return SplitPaneSelection(layout, secondary)
}

/** Picks the tab shown in the second pane: the chosen one if usable, else the first non-active tab; null when split is off. */
internal fun resolveSecondaryTabId(
    layout: SplitPaneLayout,
    tabIds: List<String>,
    activeTabId: String?,
    chosenId: String?,
): String? {
    if (layout == SplitPaneLayout.NONE) return null
    return tabIds.firstOrNull { it == chosenId && it != activeTabId } ?: tabIds.firstOrNull { it != activeTabId }
}

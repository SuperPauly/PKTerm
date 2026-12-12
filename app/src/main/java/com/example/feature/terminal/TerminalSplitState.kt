package com.example.feature.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Split-pane layout and the tab shown in its second pane. */
internal class TerminalSplitState {
    var layout by mutableStateOf(SplitPaneLayout.NONE)
        private set
    var secondaryTabId by mutableStateOf<String?>(null)
        private set

    fun cycle(tabIds: List<String>, activeTabId: String?, createSession: (() -> String)? = null) {
        val next = cycleSplitPane(SplitPaneSelection(layout, secondaryTabId), tabIds, activeTabId, createSession)
        layout = next.layout
        secondaryTabId = next.secondaryTabId
    }

    fun setSecondary(tabId: String?) {
        secondaryTabId = tabId
    }
}

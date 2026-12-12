package com.example.feature.terminal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.example.core.terminal.TerminalSelectionRange
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SessionTab
import com.example.kitty.ResolvedHyperlink

/** Primary and secondary split canvases wired to the session manager, selection and [split] state. */
@Composable
internal fun TerminalSplitCanvas(
    split: TerminalSplitState,
    tabs: List<SessionTab>,
    activeTab: SessionTab,
    font: TerminalCanvasFont,
    selectionRange: TerminalSelectionRange?,
    onSelectionChange: (TerminalSelectionRange?) -> Unit,
    platform: TerminalPlatform,
    sessions: SessionManager,
    shell: TerminalShell,
    onHyperlinkTap: (ResolvedHyperlink) -> Unit,
    onTap: () -> Unit,
) {
    val secondaryTab = remember(tabs, activeTab.id, split.secondaryTabId, split.layout) {
        resolveSecondaryTabId(split.layout, tabs.map { it.id }, activeTab.id, split.secondaryTabId)
            ?.let { id -> tabs.find { it.id == id } }
    }
    TerminalPaneContent(
        layout = split.layout,
        primary = { paneModifier ->
            TerminalPrimaryCanvas(
                tab = activeTab,
                font = font,
                selectionRange = selectionRange,
                onSelectionChange = onSelectionChange,
                platform = platform,
                onAlternateScreenScroll = { linesDelta, col, row ->
                    sessions.sendAlternateScreenScrollToActiveTab(linesDelta, col, row)
                },
                onSendRawBytes = { bytes -> sessions.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false) },
                onHyperlinkTap = onHyperlinkTap,
                onTap = onTap,
                modifier = paneModifier,
            )
        },
        secondary = { paneModifier ->
            TerminalSecondaryPane(
                tab = secondaryTab,
                font = font,
                onFocus = { id ->
                    split.setSecondary(activeTab.id)
                    shell.selectTab(sessions, id)
                },
                onOpenSecondTab = { split.setSecondary(shell.openSecondSplitTab(sessions, activeTab)) },
                modifier = paneModifier,
            )
        },
    )
}

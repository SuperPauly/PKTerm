package com.example.feature.terminal

import androidx.compose.runtime.Composable
import com.example.data.shortcuts.ShortcutEntry
import com.example.data.ssh.SessionTab
import com.example.kitty.OscSessionSnapshot

/** Fallback command palette shown when the terminal is hosted without a global palette. */
@Composable
internal fun TerminalPaletteOverlayHost(
    flags: TerminalSheetFlags,
    terminalOpen: Boolean,
    ports: TerminalOverlayPorts,
    onExecuteShortcut: (ShortcutEntry) -> Unit,
    onOpenShortcutsManager: () -> Unit,
) {
    if (!flags.showLocalCommandPalette) return
    ports.paletteOverlay(
        TerminalPaletteOverlayRequest(
            terminalOpen = terminalOpen,
            onExecuteEntry = { entry ->
                flags.showLocalCommandPalette = false
                onExecuteShortcut(entry)
            },
            onOpenShortcutManager = {
                flags.showLocalCommandPalette = false
                onOpenShortcutsManager()
            },
            onOpenVoiceAndPasteSheet = {
                flags.showLocalCommandPalette = false
                flags.commandMenuInitialTab = 0
                flags.showCommandMenuOverlay = true
            },
            onDismiss = { flags.showLocalCommandPalette = false },
        ),
    )
}

/** Phase 21 git review surface for the active tab. */
@Composable
internal fun TerminalGitReviewHost(
    flags: TerminalSheetFlags,
    activeTab: SessionTab?,
    osc: OscSessionSnapshot,
    ports: TerminalOverlayPorts,
    onOpenEditorWithPath: (String) -> Unit,
) {
    if (!flags.showGitReviewSheet || activeTab == null) return
    val target = gitReviewTarget(activeTab.title, osc.currentDir1337, osc.currentContext3008?.cwd)
    ports.gitReviewOverlay(
        TerminalGitReviewOverlayRequest(
            tab = activeTab,
            directory = target.directory,
            targetLabel = target.label,
            onOpenInCodeEditor = onOpenEditorWithPath,
            onDismiss = { flags.showGitReviewSheet = false },
        ),
    )
}

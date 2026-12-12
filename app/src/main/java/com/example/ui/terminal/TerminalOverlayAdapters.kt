package com.example.ui.terminal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.example.data.ssh.SessionManager
import com.example.data.ssh.executeReviewCommand
import com.example.feature.gitreview.GitReviewSheet
import com.example.feature.gitreview.GitReviewShell
import com.example.feature.palette.GlobalCommandPaletteOverlay
import com.example.feature.palette.PaletteShell
import com.example.feature.palette.executePaletteShortcut
import com.example.feature.terminal.TerminalOverlayPorts

/** Binds the terminal's overlay ports to the palette and git-review slices. */
@Composable
internal fun rememberTerminalOverlayPorts(sessionManager: SessionManager, palette: PaletteShell): TerminalOverlayPorts =
    remember(sessionManager, palette) {
        TerminalOverlayPorts(
            executeShortcut = ::executePaletteShortcut,
            paletteOverlay = { request ->
                GlobalCommandPaletteOverlay(
                    isTerminalOpen = request.terminalOpen,
                    searchEntries = remember(palette, request.terminalOpen) {
                        { query -> palette.search(query, request.terminalOpen) }
                    },
                    onExecuteEntry = request.onExecuteEntry,
                    onOpenShortcutManager = request.onOpenShortcutManager,
                    onOpenVoiceAndPasteSheet = request.onOpenVoiceAndPasteSheet,
                    onDismiss = request.onDismiss,
                )
            },
            gitReviewOverlay = { request ->
                val reviewHost = request.tab.host
                val reviewShell = remember(sessionManager, reviewHost) {
                    reviewHost?.let { host -> GitReviewShell { sessionManager.executeReviewCommand(host, it) } }
                }
                GitReviewSheet(
                    shell = reviewShell,
                    cwd = request.directory,
                    targetLabel = request.targetLabel,
                    onOpenInCodeEditor = request.onOpenInCodeEditor,
                    onDismiss = request.onDismiss,
                )
            },
        )
    }

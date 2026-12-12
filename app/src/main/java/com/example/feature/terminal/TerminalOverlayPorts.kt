package com.example.feature.terminal

import androidx.compose.runtime.Composable
import com.example.data.shortcuts.InAppActionId
import com.example.data.shortcuts.ShortcutEntry
import com.example.data.ssh.SessionTab

/** Runs a shortcut entry: in-app [actions] first, then raw bytes/text; [onUnhandled] when no action matches. */
internal typealias TerminalShortcutExecutor = (
    entry: ShortcutEntry,
    actions: Map<InAppActionId, () -> Unit>,
    onUnhandled: () -> Unit,
    sendBytes: (ByteArray) -> Unit,
    sendText: (String) -> Unit,
) -> Unit

internal data class TerminalPaletteOverlayRequest(
    val terminalOpen: Boolean,
    val onExecuteEntry: (ShortcutEntry) -> Unit,
    val onOpenShortcutManager: () -> Unit,
    val onOpenVoiceAndPasteSheet: () -> Unit,
    val onDismiss: () -> Unit,
)

internal data class TerminalGitReviewOverlayRequest(
    val tab: SessionTab,
    val directory: String?,
    val targetLabel: String,
    val onOpenInCodeEditor: (String) -> Unit,
    val onDismiss: () -> Unit,
)

/**
 * Seams to the palette and git-review slices. The terminal slice never imports them; the app binds
 * these ports where it wires the terminal (see `rememberTerminalOverlayPorts`).
 */
internal class TerminalOverlayPorts(
    val executeShortcut: TerminalShortcutExecutor,
    val paletteOverlay: @Composable (TerminalPaletteOverlayRequest) -> Unit,
    val gitReviewOverlay: @Composable (TerminalGitReviewOverlayRequest) -> Unit,
)

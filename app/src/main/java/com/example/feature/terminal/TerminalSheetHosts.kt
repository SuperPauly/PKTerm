package com.example.feature.terminal

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import com.example.core.contracts.VoiceControls
import com.example.data.model.MacroEntity
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SessionTab
import com.example.kitty.OscSessionSnapshot
import com.example.theme.RainglowThemes
import com.example.ui.components.CustomizeKeybarSheet
import com.example.ui.components.KeybarDefaults
import com.example.ui.components.KeybarItem
import com.example.ui.components.ThemeSelectorSheet
import com.example.ui.composer.PromptComposerSheet
import com.example.ui.composer.PromptHistoryBinding
import com.example.ui.portforward.PortForwardingSheet
import com.example.ui.terminal.CopyOutputSheet
import com.example.ui.terminal.SessionTranscriptSheet
import com.example.ui.terminal.TerminalCommandMenuOverlay
import com.example.ui.terminal.TerminalFontSelectionSheet

/** Copy-output, theme, rename, transcript, font and port-forwarding surfaces driven by [flags]. */
@Composable
internal fun TerminalSessionSheets(
    flags: TerminalSheetFlags,
    activeTab: SessionTab?,
    sessionManager: SessionManager,
    shell: TerminalShell,
) {
    // Phase 14 Copy Output Sheet (Immutable Snapshot + Native Selection + Redact Secrets)
    if (flags.showCopyOutputSheet && activeTab != null) {
        CopyOutputSheet(buffer = activeTab.buffer, onDismiss = { flags.showCopyOutputSheet = false })
    }
    // Rainglow Theme Selector Modal Sheet
    if (flags.showThemeSheet && activeTab != null) {
        ThemeSelectorSheet(
            currentTheme = activeTab.theme,
            onSelectTheme = { newTheme -> shell.setTabTheme(sessionManager, activeTab.id, newTheme) },
            onDismiss = { flags.showThemeSheet = false }
        )
    }
    // Rename Tab Dialog
    if (flags.showRenameDialog && activeTab != null) {
        TerminalRenameDialog(
            title = flags.renameInputText,
            onTitleChange = { flags.renameInputText = it },
            onSave = {
                shell.renameTab(sessionManager, activeTab.id, flags.renameInputText)
                flags.showRenameDialog = false
            },
            onCancel = { flags.showRenameDialog = false },
        )
    }
    // Session Transcript Log Modal Sheet
    if (flags.showTranscriptSheet && activeTab != null) {
        SessionTranscriptSheet(tab = activeTab, onDismiss = { flags.showTranscriptSheet = false })
    }
    // Terminal Typography & Font Selection Sheet
    if (flags.showFontSelectionSheet) {
        TerminalFontSelectionSheet(
            theme = activeTab?.theme ?: RainglowThemes.Aztec,
            onDismissRequest = { flags.showFontSelectionSheet = false }
        )
    }
    // Phase 22 SSH Port Forwarding (-L / -R) & Localhost Dev Preview Sheet
    if (flags.showPortForwardingSheet && activeTab != null) {
        PortForwardingSheet(
            sessionManager = sessionManager,
            activeTab = activeTab,
            onDismiss = { flags.showPortForwardingSheet = false }
        )
    }
}

/** Phase 21 multi-line prompt composer sheet. */
@Composable
internal fun TerminalPromptComposerHost(
    flags: TerminalSheetFlags,
    activeTab: SessionTab?,
    osc: OscSessionSnapshot,
    promptHistory: PromptHistoryBinding,
    sessionManager: SessionManager,
) {
    if (!flags.showPromptComposerSheet || activeTab == null) return
    PromptComposerSheet(
        promptHistory = promptHistory,
        targetHostLabel = activeTab.host?.label?.ifBlank { activeTab.host.host } ?: activeTab.title,
        targetTabTitle = activeTab.title,
        targetAgentLabel = osc.primaryTask7501?.let { "${it.app ?: "agent"} (${it.id})" },
        initialText = flags.promptComposerInitialText,
        remoteCwd = osc.currentDir1337 ?: osc.currentContext3008?.cwd,
        onSendBracketedPayload = { bracketedPayload ->
            sessionManager.sendBytesToActiveTab(
                bytes = bracketedPayload.toByteArray(Charsets.UTF_8),
                normalizeNewlinesToCr = false
            )
        },
        onDismiss = { flags.showPromptComposerSheet = false }
    )
}

/** Customize-keybar sheet. [onKeysChange] persists and applies the new key order. */
@Composable
internal fun TerminalKeybarCustomizer(
    flags: TerminalSheetFlags,
    keys: List<KeybarItem>,
    macros: List<MacroEntity>,
    onKeysChange: (List<KeybarItem>) -> Unit,
) {
    if (!flags.showCustomizeKeybarSheet) return
    CustomizeKeybarSheet(
        keys = keys,
        availableMacros = macros,
        onKeysReordered = onKeysChange,
        onResetToDefault = { onKeysChange(KeybarDefaults.defaultKeys) },
        onDismiss = { flags.showCustomizeKeybarSheet = false }
    )
}

/** Voice dictation, multi-line paste and OSC inspector overlay. */
@Composable
internal fun TerminalCommandMenuHost(
    flags: TerminalSheetFlags,
    activeTab: SessionTab?,
    sessionManager: SessionManager,
    voiceShell: VoiceControls,
    osc: OscSessionSnapshot,
    shortcutLabel: String,
) {
    if (!flags.showCommandMenuOverlay) return
    TerminalCommandMenuOverlay(
        voiceShell = voiceShell,
        shortcutLabel = shortcutLabel,
        bracketedPasteActive = activeTab?.buffer?.bracketedPasteMode == true,
        initialTab = flags.commandMenuInitialTab,
        oscSnapshot = osc,
        onJumpToMark = { absRow -> activeTab?.buffer?.scrollToAbsoluteRow(absRow) },
        onExecuteOsc88Resume = { sessionManager.executeOsc88Resume() },
        onClearOsc88Resume = { sessionManager.clearOsc88Resume() },
        onSimulateOscSequence = { seq -> activeTab?.parser?.processString(seq) },
        onSendText = { text -> sessionManager.sendTextToActiveTab(text) },
        onSendRawBytes = { bytes -> sessionManager.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false) },
        onDismiss = { flags.showCommandMenuOverlay = false }
    )
}

/** ConEmu OSC 9;2 queued message box. [onDismissAll] is offered only when more than one is queued. */
@Composable
internal fun TerminalMessageBoxDialog(text: String, queueSize: Int, onOk: () -> Unit, onDismissAll: () -> Unit) {
    val queueBadge = if (queueSize > 1) " (1 of $queueSize)" else ""
    AlertDialog(
        onDismissRequest = onOk,
        title = { Text("Terminal Message (OSC 9;2)$queueBadge") },
        text = { Text(text = text, fontSize = 13.sp) },
        confirmButton = {
            Button(onClick = onOk, modifier = Modifier.testTag("osc9_message_box_ok_button")) { Text("OK") }
        },
        dismissButton = if (queueSize > 1) {
            {
                TextButton(onClick = onDismissAll, modifier = Modifier.testTag("osc9_message_box_dismiss_all_button")) {
                    Text("Dismiss All")
                }
            }
        } else {
            null
        },
        modifier = Modifier.testTag("osc9_message_box_dialog")
    )
}

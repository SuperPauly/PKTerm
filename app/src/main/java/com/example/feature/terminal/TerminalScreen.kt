package com.example.feature.terminal

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.data.model.MacroEntity
import com.example.data.model.SavedSessionEntity
import com.example.data.ssh.SessionManager
import com.example.ui.terminal.TerminalContent
import kotlinx.coroutines.flow.Flow

@Composable
internal fun TerminalScreen(
    promptHistory: com.example.ui.composer.PromptHistoryBinding,
    macros: Flow<List<MacroEntity>>,
    findMacro: suspend (String) -> MacroEntity?,
    savedSessions: Flow<List<SavedSessionEntity>>,
    sessionManager: SessionManager,
    // shortcut: VoiceShell passes through to ui overlay; typed there to avoid cross-slice import
    voiceShell: Any,
    onOpenMenu: () -> Unit,
    onOpenSftp: () -> Unit,
    onOpenEditor: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenEditorWithPath: (String) -> Unit = { onOpenEditor() },
    onOpenAgents: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenShortcutsManager: () -> Unit = {},
    onOpenCommandPalette: (() -> Unit)? = null,
    onExecuteGlobalShortcut: ((com.example.data.shortcuts.ShortcutEntry) -> Unit)? = null,
    onNavigateToSavedSessions: () -> Unit = {},
    initialSharedPrompt: String? = null,
    onConsumeSharedPrompt: () -> Unit = {},
    pendingShortcut: com.example.data.shortcuts.ShortcutEntry? = null,
    onConsumeShortcut: () -> Unit = {},
) {
    // passthrough only; concrete type owned by the ui overlay call site
    @Suppress("UNCHECKED_CAST")
    val shell = voiceShell as com.example.feature.voice.VoiceShell
    com.example.ui.terminal.TerminalContent(
        promptHistory = promptHistory,
        macros = macros,
        findMacro = findMacro,
        savedSessions = savedSessions,
        sessionManager = sessionManager,
        voiceShell = shell,
        onOpenMenu = onOpenMenu,
        onOpenSftp = onOpenSftp,
        onOpenEditor = onOpenEditor,
        onOpenEditorWithPath = onOpenEditorWithPath,
        onOpenAgents = onOpenAgents,
        onOpenSettings = onOpenSettings,
        onOpenShortcutsManager = onOpenShortcutsManager,
        onOpenCommandPalette = onOpenCommandPalette,
        onExecuteGlobalShortcut = onExecuteGlobalShortcut,
        onNavigateToSavedSessions = onNavigateToSavedSessions,
        initialSharedPrompt = initialSharedPrompt,
        onConsumeSharedPrompt = onConsumeSharedPrompt,
        modifier = modifier,
        pendingShortcut = pendingShortcut,
        onConsumeShortcut = onConsumeShortcut,
    )
}

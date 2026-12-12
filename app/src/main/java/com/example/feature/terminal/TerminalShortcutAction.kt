package com.example.feature.terminal

import com.example.data.shortcuts.InAppActionId
import com.example.data.shortcuts.ShortcutEntry
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SessionTab

/** In-app palette actions the terminal owns; any other action is forwarded to the host app. */
internal enum class TerminalShortcutAction(val id: InAppActionId) {
    SPLIT(InAppActionId.SPLIT_TERMINAL),
    SEARCH_SCROLLBACK(InAppActionId.SEARCH_SCROLLBACK),
    VOICE_PROMPT_COMPOSER(InAppActionId.VOICE_PROMPT_COMPOSER),
    CLEAR(InAppActionId.CLEAR_TERMINAL),
}

internal fun terminalShortcutActions(run: (TerminalShortcutAction) -> Unit): Map<InAppActionId, () -> Unit> =
    TerminalShortcutAction.entries.associate { action -> action.id to { run(action) } }

/** Erases the visible screen and homes the cursor. */
internal fun clearTerminalScreen(tab: SessionTab) {
    val buffer = tab.buffer
    buffer.eraseScreen(2)
    buffer.cursorRow = 0
    buffer.cursorCol = 0
    buffer.markAllDirty()
}

/** Runs a palette or keybar shortcut; [onUnhandled] receives actions the terminal does not own. */
internal fun TerminalOverlayPorts.executeTerminalShortcut(
    entry: ShortcutEntry,
    sessions: SessionManager,
    sheets: TerminalSheetFlags,
    split: TerminalSplitState,
    onUnhandled: (ShortcutEntry) -> Unit,
) {
    executeShortcut(
        entry,
        terminalShortcutActions { runTerminalShortcutAction(it, sessions, sheets, split) },
        { onUnhandled(entry) },
        { sessions.sendBytesToActiveTab(it, normalizeNewlinesToCr = false) },
        { sessions.sendTextToActiveTab(it) },
    )
}

private fun runTerminalShortcutAction(
    action: TerminalShortcutAction,
    sessions: SessionManager,
    sheets: TerminalSheetFlags,
    split: TerminalSplitState,
) {
    when (action) {
        TerminalShortcutAction.SPLIT -> {
            val tabs = sessions.tabs.value
            split.cycle(tabs.map { it.id }, sessions.activeTabId.value) {
                sessions.createTestingSession("Shell ${tabs.size + 1}").id
            }
        }
        TerminalShortcutAction.SEARCH_SCROLLBACK -> sheets.showScrollbackSearchBar = true
        TerminalShortcutAction.VOICE_PROMPT_COMPOSER -> {
            sheets.commandMenuInitialTab = 0
            sheets.showCommandMenuOverlay = true
        }
        TerminalShortcutAction.CLEAR -> sessions.getActiveTab()?.let(::clearTerminalScreen)
    }
}

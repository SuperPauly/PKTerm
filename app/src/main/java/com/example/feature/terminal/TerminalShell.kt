package com.example.feature.terminal

import com.example.data.model.MacroEntity
import com.example.data.model.MacroStepType
import com.example.data.ssh.ReconnectPhase
import com.example.data.ssh.ReconnectSnapshot
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SessionTab
import com.example.theme.RainglowTheme
import kotlinx.coroutines.delay

class TerminalShell {
    private var state = TerminalState()

    fun dispatch(event: TerminalEvent, openSavedSessions: () -> Unit) {
        val transition = TerminalReducer.reduce(state, event)
        state = transition.state
        when (transition.effect) {
            TerminalEffect.OpenSavedSessions -> openSavedSessions()
            null -> Unit
        }
    }

    /** Duplicates the active tab (or opens a fresh session) for the empty split pane and returns its id. */
    internal fun openSecondSplitTab(sessions: SessionManager, active: SessionTab): String {
        val tab = sessions.duplicateTab(active.id)
            ?: sessions.createTestingSession("${active.title} (2)", active.theme)
        sessions.selectTab(active.id)
        return tab.id
    }

    internal fun selectTab(sessions: SessionManager, tabId: String) {
        sessions.selectTab(tabId)
    }

    internal fun closeTab(sessions: SessionManager, tabId: String) {
        sessions.closeTab(tabId)
    }

    /** Renames a tab to the trimmed [rawTitle]; a blank title leaves it unchanged. */
    internal fun renameTab(sessions: SessionManager, tabId: String, rawTitle: String) {
        terminalRenamedTitle(rawTitle)?.let { sessions.renameTab(tabId, it) }
    }

    internal fun setTabTheme(sessions: SessionManager, tabId: String, theme: RainglowTheme) {
        sessions.setTabTheme(tabId, theme)
    }

    /** Runs a saved macro's steps against the active tab, in order. */
    internal suspend fun runMacro(sessions: SessionManager, macro: MacroEntity) {
        for (step in macro.parseSteps()) {
            when (step.type) {
                MacroStepType.SEND_TEXT -> sessions.sendTextToActiveTab(step.payload)
                MacroStepType.PRESS_KEY -> sessions.sendKeyToActiveTab(step.keyCode)
                MacroStepType.CTRL_COMBO -> {
                    val key = step.payload.firstOrNull() ?: 'c'
                    sessions.sendBytesToActiveTab(byteArrayOf(controlCodeFor(key).toByte()))
                }
                MacroStepType.DELAY -> delay(step.delayMs)
            }
        }
    }

    internal fun reconnectBanner(
        sessions: SessionManager,
        tab: SessionTab,
        transport: String,
    ): TerminalReconnectPresentation? {
        val status = terminalReconnectStatus(tab.reconnectController.snapshot, transport, tab.host?.host.orEmpty())
            ?: return null
        return TerminalReconnectPresentation(
            statusText = status,
            workingDirectory = sessions.reconnectionManager.getTabRestoreContext(tab.id)?.lastWorkingDirectory,
            onReconnect = { sessions.triggerImmediateReconnect(tab.id) },
            onCancel = { sessions.cancelTabReconnect(tab.id) },
        )
    }
}

internal data class TerminalReconnectPresentation(
    val statusText: String,
    val workingDirectory: String?,
    val onReconnect: () -> Unit,
    val onCancel: () -> Unit,
)

internal fun terminalReconnectStatus(snapshot: ReconnectSnapshot, transport: String, host: String): String? {
    val message = when (snapshot.phase) {
        ReconnectPhase.WAITING_FOR_NETWORK -> "Waiting for mobile signal"
        ReconnectPhase.SCHEDULED_RETRY -> "Restoring session in ${snapshot.remainingSeconds}s"
        ReconnectPhase.RECONNECTING -> "Restoring $host"
        ReconnectPhase.IDLE, ReconnectPhase.CONNECTED, ReconnectPhase.CANCELLED -> return null
    }
    return "Reconnection Manager ($transport): $message (Attempt #${snapshot.attempt})..."
}

package com.example

import android.app.Application
import com.example.core.runtime.AppRegistry
import com.example.core.runtime.MachineSessionHub
import com.example.core.runtime.NotificationAction
import com.example.core.runtime.NotificationActionBridge
import com.example.core.runtime.buildAppContributions
import com.example.data.agents.AgentRepository
import com.example.data.db.AppDatabase
import com.example.data.security.BiometricKeyGate
import com.example.data.shortcuts.ShortcutsYamlStore
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SshKeepAliveController
import com.example.feature.gitreview.GitReviewPlugin
import com.example.feature.sshvault.SshVaultPlugin
import com.example.feature.terminal.TerminalPlugin
import com.example.feature.workspace.WorkspacePlugin
import com.example.ui.terminal.OscEventBus
import com.example.ui.terminal.TerminalFontManager
import com.example.ui.terminal.TerminalNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class PkTermApplication : Application() {
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val machineSessions = MachineSessionHub(sessionScope)

    val registry: AppRegistry = buildAppContributions(
        listOf(TerminalPlugin, GitReviewPlugin, SshVaultPlugin, WorkspacePlugin),
    )

    val biometricKeyGate = BiometricKeyGate()
    val terminalFonts = TerminalFontManager()
    val terminalNotifications = TerminalNotificationManager()
    val oscEvents = OscEventBus(terminalNotifications)
    val sshKeepAlive = SshKeepAliveController()
    val shortcutsStore = ShortcutsYamlStore()

    val database: AppDatabase by lazy { AppDatabase.create(this) }
    val sessionManager: SessionManager by lazy {
        SessionManager(sessionScope, database, this, machineSessions, terminalNotifications, oscEvents, sshKeepAlive)
    }

    val notificationActions = NotificationActionBridge { tab, agent, action ->
        when (action) {
            NotificationAction.Approve -> AgentRepository.approveAgent(sessionManager, tab.value, agent.value)
            NotificationAction.Deny -> AgentRepository.denyAgent(sessionManager, tab.value, agent.value)
            is NotificationAction.Reply -> AgentRepository.replyToAgent(sessionManager, tab.value, agent.value, action.text)
        }
    }
}

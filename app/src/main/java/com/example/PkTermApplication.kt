package com.example

import android.app.Application
import com.example.core.runtime.MachineSessionHub
import com.example.core.runtime.NotificationAction
import com.example.core.runtime.NotificationActionBridge
import com.example.core.runtime.buildAppContributions
import com.example.data.agents.AgentRepository
import com.example.data.db.AppDatabase
import com.example.data.ssh.SessionManager
import com.example.feature.gitreview.GitReviewPlugin
import com.example.feature.sshvault.SshVaultPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class PkTermApplication : Application() {
    val registry = buildAppContributions(listOf(GitReviewPlugin, SshVaultPlugin))

    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val machineSessions = MachineSessionHub(sessionScope)

    val sessionManager: SessionManager by lazy {
        SessionManager(sessionScope, AppDatabase.getDatabase(this), this, machineSessions)
    }

    val notificationActions = NotificationActionBridge { tab, agent, action ->
        when (action) {
            NotificationAction.Approve -> AgentRepository.approveAgent(sessionManager, tab.value, agent.value)
            NotificationAction.Deny -> AgentRepository.denyAgent(sessionManager, tab.value, agent.value)
            is NotificationAction.Reply -> AgentRepository.replyToAgent(sessionManager, tab.value, agent.value, action.text)
        }
    }
}

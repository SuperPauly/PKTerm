package com.example.core.runtime

import com.example.core.contracts.AgentId
import com.example.core.contracts.TabId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

sealed interface NotificationAction {
    data object Approve : NotificationAction
    data object Deny : NotificationAction
    data class Reply(val text: String) : NotificationAction
}

class NotificationActionBridge(
    private val deliver: (TabId, AgentId, NotificationAction) -> Boolean,
) {
    private data class Token(val value: String, val issuedAt: Long)

    private val tokens = ConcurrentHashMap<Pair<TabId, AgentId>, Token>()

    fun issue(tab: TabId, agent: AgentId, nowMs: Long = System.currentTimeMillis()): String {
        val token = Token(UUID.randomUUID().toString(), nowMs)
        tokens[tab to agent] = token
        return token.value
    }

    fun dispatch(
        tab: TabId,
        agent: AgentId,
        value: String?,
        action: NotificationAction,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val key = tab to agent
        val token = tokens[key] ?: return false
        return token.value == value && tokens.remove(key, token) &&
            nowMs - token.issuedAt in 0..TOKEN_TTL_MS && deliver(tab, agent, action)
    }

    private companion object {
        const val TOKEN_TTL_MS = 3_600_000L
    }
}

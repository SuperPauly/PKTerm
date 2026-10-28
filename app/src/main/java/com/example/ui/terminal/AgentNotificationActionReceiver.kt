package com.example.ui.terminal

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.example.data.agents.AgentRepository
import com.example.data.ssh.SessionManager
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * BroadcastReceiver for Phase 20 ADE "Needs you" interactive notification actions:
 * - Approve (`ACTION_AGENT_APPROVE`) -> dispatches `"y\r"` to the exact `(sessionId, agentId)`
 * - Deny (`ACTION_AGENT_DENY`) -> dispatches `"n\r"` to the exact `(sessionId, agentId)`
 * - Inline Reply (`ACTION_AGENT_REPLY`) -> extracts [RemoteInput] text and dispatches it to `(sessionId, agentId)`
 *
 * Enforces strict `(sessionId, agentId, actionToken)` validation so notification actions
 * never inject input into the wrong session or replay stale tokens.
 */
class AgentNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent == null) return
        handleActionIntent(context, intent)
    }

    companion object {
        const val ACTION_AGENT_APPROVE = "com.example.kittyssh.ACTION_AGENT_APPROVE"
        const val ACTION_AGENT_DENY = "com.example.kittyssh.ACTION_AGENT_DENY"
        const val ACTION_AGENT_REPLY = "com.example.kittyssh.ACTION_AGENT_REPLY"

        const val EXTRA_SESSION_ID = "extra_ade_session_id"
        const val EXTRA_AGENT_ID = "extra_ade_agent_id"
        const val EXTRA_HOST_LABEL = "extra_ade_host_label"
        const val EXTRA_ACTION_TOKEN = "extra_ade_action_token"
        const val EXTRA_NOTIFICATION_ID = "extra_ade_notification_id"
        const val KEY_REMOTE_INPUT_REPLY = "key_ade_remote_input_reply"

        private data class IssuedToken(
            val sessionId: String,
            val agentId: String,
            val token: String,
            val issuedAtMs: Long
        )

        private const val TOKEN_TTL_MS = 60 * 60 * 1000L // 1 hour

        private val activeTokens = ConcurrentHashMap<String, IssuedToken>()

        @Volatile
        private var registeredSessionManager: SessionManager? = null

        @Volatile
        var testDispatchListener: ((sessionId: String, agentId: String, payload: String) -> Unit)? = null

        fun registerSessionManager(sessionManager: SessionManager?) {
            registeredSessionManager = sessionManager
        }

        private fun compositeKey(sessionId: String, agentId: String): String = "$sessionId::$agentId"

        /**
         * Issues a fresh per-notification action token bound to `(sessionId, agentId)`.
         */
        fun issueActionToken(
            sessionId: String,
            agentId: String,
            nowMs: Long = System.currentTimeMillis()
        ): String {
            val token = UUID.randomUUID().toString()
            activeTokens[compositeKey(sessionId, agentId)] = IssuedToken(
                sessionId = sessionId,
                agentId = agentId,
                token = token,
                issuedAtMs = nowMs
            )
            return token
        }

        fun clearTokensForSession(sessionId: String) {
            val prefix = "$sessionId::"
            val keys = activeTokens.keys().toList()
            for (k in keys) {
                if (k.startsWith(prefix)) {
                    activeTokens.remove(k)
                }
            }
        }

        fun clearAllTokens() {
            activeTokens.clear()
        }

        /**
         * Validates and consumes the token for `(sessionId, agentId)`.
         */
        fun validateAndConsumeToken(
            sessionId: String,
            agentId: String,
            token: String?,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            if (sessionId.isBlank() || token.isNullOrBlank()) return false
            val key = compositeKey(sessionId, agentId.ifBlank { "default" })
            val issued = activeTokens[key] ?: return false
            if (issued.sessionId != sessionId || issued.token != token) return false
            if (nowMs - issued.issuedAtMs > TOKEN_TTL_MS) {
                activeTokens.remove(key)
                return false
            }
            activeTokens.remove(key)
            return true
        }

        /**
         * Processes an action intent (callable from BroadcastReceiver.onReceive and unit tests).
         * Returns true if the action was authenticated, matched an active session, and dispatched.
         */
        fun handleActionIntent(
            context: Context?,
            intent: Intent,
            sessionManagerOverride: SessionManager? = null,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            val action = intent.action ?: return false
            val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
            val agentId = intent.getStringExtra(EXTRA_AGENT_ID).orEmpty().ifBlank { "default" }
            val token = intent.getStringExtra(EXTRA_ACTION_TOKEN)
            val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
            val remoteInputBundle = try {
                RemoteInput.getResultsFromIntent(intent)
            } catch (_: Throwable) {
                null
            }
            val replyCharSeq = remoteInputBundle?.getCharSequence(KEY_REMOTE_INPUT_REPLY)
                ?: intent.getStringExtra(KEY_REMOTE_INPUT_REPLY)

            val dispatched = handleActionPayload(
                action = action,
                sessionId = sessionId,
                agentId = agentId,
                token = token,
                replyText = replyCharSeq?.toString(),
                sessionManagerOverride = sessionManagerOverride,
                nowMs = nowMs
            )

            if (dispatched && context != null && notificationId != 0) {
                try {
                    NotificationManagerCompat.from(context).cancel(notificationId)
                } catch (_: Exception) {
                }
            }
            return dispatched
        }

        fun handleActionPayload(
            action: String,
            sessionId: String,
            agentId: String,
            token: String?,
            replyText: String? = null,
            sessionManagerOverride: SessionManager? = null,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            val normalizedAgentId = agentId.ifBlank { "default" }
            if (!validateAndConsumeToken(sessionId, normalizedAgentId, token, nowMs)) {
                return false
            }

            val sm = sessionManagerOverride ?: registeredSessionManager
            return when (action) {
                ACTION_AGENT_APPROVE -> {
                    val payload = "y\r"
                    testDispatchListener?.invoke(sessionId, normalizedAgentId, payload)
                    if (sm != null) {
                        AgentRepository.approveAgent(sm, sessionId, normalizedAgentId, payload)
                    } else {
                        testDispatchListener != null
                    }
                }
                ACTION_AGENT_DENY -> {
                    val payload = "n\r"
                    testDispatchListener?.invoke(sessionId, normalizedAgentId, payload)
                    if (sm != null) {
                        AgentRepository.denyAgent(sm, sessionId, normalizedAgentId, payload)
                    } else {
                        testDispatchListener != null
                    }
                }
                ACTION_AGENT_REPLY -> {
                    val cleanReply = replyText?.trimEnd('\r', '\n').orEmpty()
                    if (cleanReply.isEmpty()) return false
                    val formatted = if (cleanReply.contains('\n')) {
                        val sanitized = cleanReply.replace("\u001b[201~", "")
                        "\u001b[200~$sanitized\u001b[201~\r"
                    } else {
                        "$cleanReply\r"
                    }
                    testDispatchListener?.invoke(sessionId, normalizedAgentId, formatted)
                    if (sm != null) {
                        AgentRepository.replyToAgent(sm, sessionId, normalizedAgentId, cleanReply)
                    } else {
                        testDispatchListener != null
                    }
                }
                else -> false
            }
        }
    }
}

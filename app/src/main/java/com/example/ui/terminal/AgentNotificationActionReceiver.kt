package com.example.ui.terminal

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.example.PkTermApplication
import com.example.core.contracts.AgentId
import com.example.core.contracts.TabId
import com.example.core.runtime.NotificationAction

class AgentNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val application = context.applicationContext as? PkTermApplication ?: return
        val tab = intent.getStringExtra(EXTRA_SESSION_ID)?.takeIf(String::isNotBlank)?.let(::TabId)
        val agent = AgentId(intent.getStringExtra(EXTRA_AGENT_ID).orEmpty().ifBlank { "default" })
        val action = notificationAction(intent)
        if (tab == null || action == null) return
        val token = intent.getStringExtra(EXTRA_ACTION_TOKEN)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        if (application.notificationActions.dispatch(tab, agent, token, action) && notificationId != 0) {
            NotificationManagerCompat.from(context).cancel(notificationId)
        }
    }

    private fun notificationAction(intent: Intent): NotificationAction? = when (intent.action) {
        ACTION_AGENT_APPROVE -> NotificationAction.Approve
        ACTION_AGENT_DENY -> NotificationAction.Deny
        ACTION_AGENT_REPLY -> {
            val reply = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REMOTE_INPUT_REPLY)?.toString()
                ?: intent.getStringExtra(KEY_REMOTE_INPUT_REPLY)
            reply?.trimEnd('\r', '\n')?.takeIf(String::isNotEmpty)?.let { NotificationAction.Reply(it) }
        }
        else -> null
    }

    companion object {
        const val ACTION_AGENT_APPROVE = "com.example.vtneo.ACTION_AGENT_APPROVE"
        const val ACTION_AGENT_DENY = "com.example.vtneo.ACTION_AGENT_DENY"
        const val ACTION_AGENT_REPLY = "com.example.vtneo.ACTION_AGENT_REPLY"

        const val EXTRA_SESSION_ID = "extra_ade_session_id"
        const val EXTRA_AGENT_ID = "extra_ade_agent_id"
        const val EXTRA_ACTION_TOKEN = "extra_ade_action_token"
        const val EXTRA_NOTIFICATION_ID = "extra_ade_notification_id"
        const val KEY_REMOTE_INPUT_REPLY = "key_ade_remote_input_reply"
    }
}

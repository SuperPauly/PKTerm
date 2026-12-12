package com.example.ui.terminal

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.core.contracts.AgentId
import com.example.core.contracts.TabId
import com.example.core.runtime.NotificationActionBridge
import com.example.data.agents.AgentRecord
import com.example.kitty.Osc7501State
import com.example.kitty.Osc9PolicyConfig
import com.example.kitty.OscCommandPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class TerminalOscNotification(
    val id: Long = System.nanoTime(),
    val oscCode: Int,
    val title: String,
    val message: String,
    val uri: String? = null,
    val clipboardText: String? = null,
    val sessionTitle: String? = "Terminal",
    val tabId: String = "",
    val hostId: String = "local",
    val hostLabel: String = sessionTitle ?: "Terminal",
    val agentId: String = "default",
    val agentState: Osc7501State? = null,
    val agentKind: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val isErrorState: Boolean = false,
    val isTaskCompletion: Boolean = false
)

enum class NotificationDisplayMode {
    IN_APP_BANNER,
    SYSTEM_TRAY,
    BOTH
}

data class TerminalNotificationConfig(
    val popupEnabled: Boolean = true,
    val vibrateEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val osc9Enabled: Boolean = true,
    val osc99Enabled: Boolean = true,
    val osc777Enabled: Boolean = true,
    val osc7501Enabled: Boolean = true,
    val osc7501Notifications: Boolean = true,
    val osc133CommandAlertsEnabled: Boolean = true,
    val osc133Notifications: Boolean = true,
    val osc8HyperlinksEnabled: Boolean = true,
    val osc52ClipboardWriteEnabled: Boolean = true,
    val osc52ClipboardReadPromptEnabled: Boolean = true,
    val osc52ReadPromptEnabled: Boolean = true,
    val osc88ResumePromptEnabled: Boolean = true,
    val osc52MaxBytes: Int = 1024 * 1024,
    val displayMode: NotificationDisplayMode = NotificationDisplayMode.BOTH,
    val speakerBellEnabled: Boolean = true,
    val vibrateOnBell: Boolean = true,
    val bellFrequencyHz: Int = 880,
    val commandMenuRequiresCtrl: Boolean = true,
    val commandMenuShortcutKey: String = "P",
    val osc9PolicyConfig: Osc9PolicyConfig = Osc9PolicyConfig(),
    val decMode2034Policy: OscCommandPolicy = OscCommandPolicy.ALLOW,
    val decMode2034MaxLines: Int = 500,
    val flagSecureEnabled: Boolean = false,
    val biometricKeyGateEnabled: Boolean = false
)

/**
 * Structured representation of an ADE notification built for Phase 20 (used both by Android
 * NotificationCompat builder and deterministic unit tests).
 */
data class AdeNotificationSpec(
    val channelId: String,
    val channelLabel: String,
    val sessionId: String,
    val agentId: String,
    val hostGroupKey: String,
    val title: String,
    val body: String,
    val actionToken: String?,
    val hasApproveAction: Boolean,
    val hasDenyAction: Boolean,
    val hasInlineReplyAction: Boolean,
    val authenticationRequiredOnApprove: Boolean
)

class TerminalNotificationManager {
    companion object {
        const val CHANNEL_ID_ALERTS = "kitty_terminal_osc_alerts"
        const val CHANNEL_ID_CLIPBOARD = "kitty_terminal_osc_clipboard"

        // Phase 20 Dedicated ADE Notification Channels
        const val CHANNEL_ADE_NEEDS_YOU = "kitty_ade_needs_you_channel"
        const val CHANNEL_ADE_FINISHED = "kitty_ade_finished_channel"
        const val CHANNEL_ADE_RUNNING = "kitty_ade_running_channel"

        private const val PREFS_NAME = "kitty_terminal_notifications_prefs"
        private const val TAB_RATE_LIMIT_WINDOW_MS = 1_500L
    }

    private val notificationIdGenerator = AtomicInteger(4000)

    private val _configFlow = MutableStateFlow(TerminalNotificationConfig())
    val configFlow: StateFlow<TerminalNotificationConfig> = _configFlow.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(true)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    private val _latestInAppAlert = MutableStateFlow<TerminalOscNotification?>(null)
    val latestInAppAlert: StateFlow<TerminalOscNotification?> = _latestInAppAlert.asStateFlow()

    // Tracks tabs where OSC 7501 is actively reporting so legacy OSC 9/777/99 alerts on the same tab are deduplicated
    private val activeOsc7501Tabs = ConcurrentHashMap<String, Long>()

    // Tracks the last emitted ADE state signature per (tabId, agentId) to suppress duplicate re-reports
    private val lastReportedAdeSignatures = ConcurrentHashMap<String, String>()

    // Per-tab rate limiting timestamps
    private val lastTabNotificationAtMs = ConcurrentHashMap<String, Long>()

    fun init(context: Context?) {
        if (context == null) return
        ensureNotificationChannels(context)
        _configFlow.value = loadConfig(context)
    }

    fun getConfig(context: Context? = null): TerminalNotificationConfig {
        if (context != null && _configFlow.value == TerminalNotificationConfig()) {
            _configFlow.value = loadConfig(context)
        }
        return _configFlow.value
    }

    fun setAppInForeground(inForeground: Boolean) {
        _isAppInForeground.value = inForeground
    }

    fun dismissInAppAlert() {
        _latestInAppAlert.value = null
    }

    fun shouldRequestNotificationPermissionOnSessionInit(context: Context?): Boolean {
        if (context == null) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return !prefs.getBoolean("notif_perm_prompted_session_init", false)
    }

    fun markNotificationPermissionRequestedOnSessionInit(context: Context?) {
        if (context == null) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("notif_perm_prompted_session_init", true)
            .apply()
    }

    fun updateConfig(
        context: Context?,
        popupEnabled: Boolean? = null,
        vibrateEnabled: Boolean? = null,
        soundEnabled: Boolean? = null,
        osc9Enabled: Boolean? = null,
        osc99Enabled: Boolean? = null,
        osc777Enabled: Boolean? = null,
        osc7501Notifications: Boolean? = null,
        osc133Notifications: Boolean? = null,
        osc8HyperlinksEnabled: Boolean? = null,
        osc52ClipboardWriteEnabled: Boolean? = null,
        osc52ReadPromptEnabled: Boolean? = null,
        osc88ResumePromptEnabled: Boolean? = null,
        osc52MaxBytes: Int? = null,
        displayMode: NotificationDisplayMode? = null,
        speakerBellEnabled: Boolean? = null,
        vibrateOnBell: Boolean? = null,
        bellFrequencyHz: Int? = null,
        commandMenuRequiresCtrl: Boolean? = null,
        commandMenuShortcutKey: String? = null,
        osc9PolicyConfig: Osc9PolicyConfig? = null,
        decMode2034Policy: OscCommandPolicy? = null,
        decMode2034MaxLines: Int? = null,
        flagSecureEnabled: Boolean? = null,
        biometricKeyGateEnabled: Boolean? = null
    ) {
        val current = _configFlow.value
        val updated = current.copy(
            popupEnabled = popupEnabled ?: current.popupEnabled,
            vibrateEnabled = vibrateEnabled ?: current.vibrateEnabled,
            soundEnabled = soundEnabled ?: current.soundEnabled,
            osc9Enabled = osc9Enabled ?: current.osc9Enabled,
            osc99Enabled = osc99Enabled ?: current.osc99Enabled,
            osc777Enabled = osc777Enabled ?: current.osc777Enabled,
            osc7501Enabled = osc7501Notifications ?: current.osc7501Enabled,
            osc7501Notifications = osc7501Notifications ?: current.osc7501Notifications,
            osc133CommandAlertsEnabled = osc133Notifications ?: current.osc133CommandAlertsEnabled,
            osc133Notifications = osc133Notifications ?: current.osc133Notifications,
            osc8HyperlinksEnabled = osc8HyperlinksEnabled ?: current.osc8HyperlinksEnabled,
            osc52ClipboardWriteEnabled = osc52ClipboardWriteEnabled ?: current.osc52ClipboardWriteEnabled,
            osc52ClipboardReadPromptEnabled = osc52ReadPromptEnabled ?: current.osc52ClipboardReadPromptEnabled,
            osc52ReadPromptEnabled = osc52ReadPromptEnabled ?: current.osc52ReadPromptEnabled,
            osc88ResumePromptEnabled = osc88ResumePromptEnabled ?: current.osc88ResumePromptEnabled,
            osc52MaxBytes = osc52MaxBytes ?: current.osc52MaxBytes,
            displayMode = displayMode ?: current.displayMode,
            speakerBellEnabled = speakerBellEnabled ?: current.speakerBellEnabled,
            vibrateOnBell = vibrateOnBell ?: current.vibrateOnBell,
            bellFrequencyHz = bellFrequencyHz ?: current.bellFrequencyHz,
            commandMenuRequiresCtrl = commandMenuRequiresCtrl ?: current.commandMenuRequiresCtrl,
            commandMenuShortcutKey = commandMenuShortcutKey ?: current.commandMenuShortcutKey,
            osc9PolicyConfig = osc9PolicyConfig ?: current.osc9PolicyConfig,
            decMode2034Policy = decMode2034Policy ?: current.decMode2034Policy,
            decMode2034MaxLines = decMode2034MaxLines ?: current.decMode2034MaxLines,
            flagSecureEnabled = flagSecureEnabled ?: current.flagSecureEnabled,
            biometricKeyGateEnabled = biometricKeyGateEnabled ?: current.biometricKeyGateEnabled
        )
        _configFlow.value = updated
        if (context != null) {
            saveConfig(context, updated)
        }
    }

    fun ensureNotificationChannels(context: Context) {
        ensureChannelsCreated(context)
    }

    fun ensureChannelsCreated(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val alertsChannel = NotificationChannel(
                CHANNEL_ID_ALERTS,
                "Terminal Alerts (OSC 9 / 99 / 777)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Desktop notifications triggered by terminal commands and scripts"
                enableVibration(true)
            }

            val clipboardChannel = NotificationChannel(
                CHANNEL_ID_CLIPBOARD,
                "Terminal Clipboard Events (OSC 52)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Notifications when remote SSH sessions copy text to your local clipboard"
            }

            val adeNeedsYouChannel = NotificationChannel(
                CHANNEL_ADE_NEEDS_YOU,
                "Needs you",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts when an AI agent or command is blocked waiting for approval or input (OSC 7501)"
                enableVibration(true)
            }

            val adeFinishedChannel = NotificationChannel(
                CHANNEL_ADE_FINISHED,
                "Finished",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifications when an AI agent or long-running task finishes or errors (OSC 7501 done/error)"
            }

            val adeRunningChannel = NotificationChannel(
                CHANNEL_ADE_RUNNING,
                "Running",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Low-importance ongoing summary of active SSH sessions and working agents"
                setShowBadge(false)
            }

            manager.createNotificationChannel(alertsChannel)
            manager.createNotificationChannel(clipboardChannel)
            manager.createNotificationChannel(adeNeedsYouChannel)
            manager.createNotificationChannel(adeFinishedChannel)
            manager.createNotificationChannel(adeRunningChannel)
        }
    }

    fun resetDeduplicationState() {
        activeOsc7501Tabs.clear()
        lastReportedAdeSignatures.clear()
        lastTabNotificationAtMs.clear()
    }

    /**
     * Marks `OSC 7501` as actively reporting on [tabId] so legacy `OSC 9`/`777`/`99` notifications
     * on the same tab can be deduplicated.
     */
    fun markOsc7501ActiveForTab(tabId: String, nowMs: Long = System.currentTimeMillis()) {
        if (tabId.isNotBlank()) {
            activeOsc7501Tabs[tabId] = nowMs
        }
    }

    fun clearOsc7501ForTab(tabId: String) {
        if (tabId.isNotBlank()) {
            activeOsc7501Tabs.remove(tabId)
            val prefix = "$tabId::"
            for (k in lastReportedAdeSignatures.keys().toList()) {
                if (k.startsWith(prefix)) {
                    lastReportedAdeSignatures.remove(k)
                }
            }
            lastTabNotificationAtMs.remove(tabId)
        }
    }

    /**
     * Returns true if a legacy `OSC 9`, `OSC 777`, or `OSC 99` notification on [tabId] should be
     * suppressed because `OSC 7501` is actively reporting structured status for that tab.
     */
    fun shouldSuppressLegacyOscNotification(
        oscCode: Int,
        tabId: String,
        nowMs: Long = System.currentTimeMillis(),
        activeWindowMs: Long = 10 * 60 * 1000L
    ): Boolean {
        if (tabId.isBlank()) return false
        if (oscCode != 9 && oscCode != 777 && oscCode != 99) return false
        val last7501At = activeOsc7501Tabs[tabId] ?: return false
        return (nowMs - last7501At) in 0..activeWindowMs
    }

    /**
     * Evaluates an [AgentRecord] transition while unfocused and builds an [AdeNotificationSpec]
     * if it should trigger a **Needs you** (`blocked`) or **Finished** (`done`/`error`) notification.
     * Suppresses duplicate re-reports and enforces per-tab rate limiting.
     */
    fun buildAdeNotificationSpecForTransition(
        record: AgentRecord,
        actions: NotificationActionBridge,
        isTabFocused: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        enforceRateLimit: Boolean = false
    ): AdeNotificationSpec? {
        markOsc7501ActiveForTab(record.tabId, nowMs)

        val signature = "${record.state.wireName}|${record.kind.orEmpty()}|${record.title}|${record.message.orEmpty()}"
        val key = "${record.tabId}::${record.id}"
        val previousSignature = lastReportedAdeSignatures.put(key, signature)

        val targetChannel = when (record.state) {
            Osc7501State.BLOCKED -> CHANNEL_ADE_NEEDS_YOU to "Needs you"
            Osc7501State.DONE, Osc7501State.ERROR -> CHANNEL_ADE_FINISHED to "Finished"
            else -> null
        }
        val eligible = previousSignature != signature && !isTabFocused
        if (!eligible || targetChannel == null) return null
        return if (!enforceRateLimit || allowAdeNotification(record, nowMs)) {
            adeNotificationSpec(record, actions, targetChannel, nowMs)
        } else {
            null
        }
    }

    private fun allowAdeNotification(record: AgentRecord, nowMs: Long): Boolean {
        if (record.tabId.isBlank()) return true
        val previous = lastTabNotificationAtMs[record.tabId] ?: 0L
        val limited = previous > 0L && nowMs - previous < TAB_RATE_LIMIT_WINDOW_MS && record.state != Osc7501State.BLOCKED
        if (!limited) lastTabNotificationAtMs[record.tabId] = nowMs
        return !limited
    }

    private fun adeNotificationSpec(
        record: AgentRecord,
        actions: NotificationActionBridge,
        targetChannel: Pair<String, String>,
        nowMs: Long,
    ): AdeNotificationSpec {
        val isBlocked = record.state == Osc7501State.BLOCKED
        val token = if (isBlocked && record.tabId.isNotBlank() && record.id.isNotBlank()) {
            actions.issue(TabId(record.tabId), AgentId(record.id), nowMs)
        } else {
            null
        }

        val kindSuffix = record.kind?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        val title = when (record.state) {
            Osc7501State.BLOCKED -> "[${record.hostLabel}] ${record.app}: Needs you$kindSuffix"
            Osc7501State.ERROR -> "[${record.hostLabel}] ${record.app}: Error"
            Osc7501State.DONE -> "[${record.hostLabel}] ${record.app}: Finished"
            else -> "[${record.hostLabel}] ${record.app}"
        }
        val body = listOfNotNull(
            record.title.takeIf { it.isNotBlank() },
            record.message?.takeIf { it.isNotBlank() }
        ).joinToString(" — ").ifBlank { "Session ${record.tabTitle}" }

        return AdeNotificationSpec(
            channelId = targetChannel.first,
            channelLabel = targetChannel.second,
            sessionId = record.tabId,
            agentId = record.id,
            hostGroupKey = "ade_host_${record.hostId.ifBlank { "local" }}",
            title = title,
            body = body,
            actionToken = token,
            hasApproveAction = isBlocked,
            hasDenyAction = isBlocked,
            hasInlineReplyAction = isBlocked,
            authenticationRequiredOnApprove = isBlocked
        )
    }

    /**
     * Posts a structured ADE notification (**Needs you** or **Finished**) to the Android system tray
     * with interactive `Approve`, `Deny`, and inline `RemoteInput` `Reply` actions for `blocked` states.
     */
    fun postAdeNotification(
        context: Context,
        spec: AdeNotificationSpec,
        config: TerminalNotificationConfig = getConfig(context)
    ): Int? {
        if (!config.osc7501Enabled || !config.osc7501Notifications) return null
        ensureChannelsCreated(context)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return null
        }

        val notifId = (spec.sessionId + "::" + spec.agentId).hashCode().let {
            if (it == 0) notificationIdGenerator.incrementAndGet() else kotlin.math.abs(it)
        }

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("extra_focus_tab_id", spec.sessionId)
            putExtra("extra_focus_agent_id", spec.agentId)
        }
        val tapPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val priority = if (spec.channelId == CHANNEL_ADE_NEEDS_YOU) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }

        val builder = NotificationCompat.Builder(context, spec.channelId)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(spec.title)
            .setContentText(spec.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(spec.body))
            .setPriority(priority)
            .setCategory(
                if (spec.channelId == CHANNEL_ADE_NEEDS_YOU) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_STATUS
            )
            .setGroup(spec.hostGroupKey)
            .setAutoCancel(true)
            .setContentIntent(tapPendingIntent)

        if (spec.actionToken != null) {
            // 1. Approve Action (authentication required for destructive/permission approvals)
            if (spec.hasApproveAction) {
                val approveIntent = Intent(context, AgentNotificationActionReceiver::class.java).apply {
                    action = AgentNotificationActionReceiver.ACTION_AGENT_APPROVE
                    putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, spec.sessionId)
                    putExtra(AgentNotificationActionReceiver.EXTRA_AGENT_ID, spec.agentId)
                    putExtra(AgentNotificationActionReceiver.EXTRA_ACTION_TOKEN, spec.actionToken)
                    putExtra(AgentNotificationActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
                }
                val approvePi = PendingIntent.getBroadcast(
                    context,
                    notifId + 1,
                    approveIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val approveAction = NotificationCompat.Action.Builder(
                    android.R.drawable.ic_input_add,
                    "Approve",
                    approvePi
                )
                    .setAuthenticationRequired(spec.authenticationRequiredOnApprove)
                    .build()
                builder.addAction(approveAction)
            }

            // 2. Deny Action
            if (spec.hasDenyAction) {
                val denyIntent = Intent(context, AgentNotificationActionReceiver::class.java).apply {
                    action = AgentNotificationActionReceiver.ACTION_AGENT_DENY
                    putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, spec.sessionId)
                    putExtra(AgentNotificationActionReceiver.EXTRA_AGENT_ID, spec.agentId)
                    putExtra(AgentNotificationActionReceiver.EXTRA_ACTION_TOKEN, spec.actionToken)
                    putExtra(AgentNotificationActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
                }
                val denyPi = PendingIntent.getBroadcast(
                    context,
                    notifId + 2,
                    denyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val denyAction = NotificationCompat.Action.Builder(
                    android.R.drawable.ic_delete,
                    "Deny",
                    denyPi
                )
                    .setAuthenticationRequired(true)
                    .build()
                builder.addAction(denyAction)
            }

            // 3. Inline Reply Action via RemoteInput
            if (spec.hasInlineReplyAction) {
                val remoteInput = RemoteInput.Builder(AgentNotificationActionReceiver.KEY_REMOTE_INPUT_REPLY)
                    .setLabel("Reply to ${spec.agentId}...")
                    .build()
                val replyIntent = Intent(context, AgentNotificationActionReceiver::class.java).apply {
                    action = AgentNotificationActionReceiver.ACTION_AGENT_REPLY
                    putExtra(AgentNotificationActionReceiver.EXTRA_SESSION_ID, spec.sessionId)
                    putExtra(AgentNotificationActionReceiver.EXTRA_AGENT_ID, spec.agentId)
                    putExtra(AgentNotificationActionReceiver.EXTRA_ACTION_TOKEN, spec.actionToken)
                    putExtra(AgentNotificationActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
                }
                val mutableFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val replyPi = PendingIntent.getBroadcast(
                    context,
                    notifId + 3,
                    replyIntent,
                    mutableFlags
                )
                val replyAction = NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_send,
                    "Reply",
                    replyPi
                )
                    .addRemoteInput(remoteInput)
                    .setAuthenticationRequired(true)
                    .build()
                builder.addAction(replyAction)
            }
        }

        try {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
            return notifId
        } catch (_: SecurityException) {
            return null
        }
    }

    fun dispatchNotification(
        context: Context?,
        event: TerminalOscNotification,
        fromBackgroundMonitor: Boolean = false
    ) {
        val cfg = getConfig(context)
        if (!isOscEnabled(cfg, event.oscCode)) return

        // Phase 20 deduplication: suppress legacy OSC 9/777/99 when OSC 7501 is actively reporting on the same tab
        if (event.oscCode == 7501) {
            markOsc7501ActiveForTab(event.tabId, event.timestamp)
        } else if (shouldSuppressLegacyOscNotification(event.oscCode, event.tabId, event.timestamp)) {
            return
        }

        // Update in-app alert banner if popupEnabled
        if (cfg.popupEnabled && !fromBackgroundMonitor) {
            _latestInAppAlert.value = event
        }

        if (cfg.soundEnabled) {
            TerminalSoundPlayer.playNotificationChimeAsync()
        }
        if (cfg.vibrateEnabled && context != null) {
            TerminalSoundPlayer.triggerVibration(context, durationMs = 70L)
        }

        if (context != null && (cfg.popupEnabled || fromBackgroundMonitor)) {
            postSystemNotification(context, event, cfg)
        }
    }

    fun loadConfig(context: Context): TerminalNotificationConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val modeName = prefs.getString("display_mode", NotificationDisplayMode.BOTH.name)
            ?: NotificationDisplayMode.BOTH.name
        val mode = try {
            NotificationDisplayMode.valueOf(modeName)
        } catch (_: Exception) {
            NotificationDisplayMode.BOTH
        }
        val osc7501 = prefs.getBoolean("osc7501_enabled", true)
        val osc133 = prefs.getBoolean("osc133_alerts_enabled", true)
        val osc52Read = prefs.getBoolean("osc52_read_prompt_enabled", true)
        val defaultPolicy = Osc9PolicyConfig()
        val loadedOsc9Policy = Osc9PolicyConfig(
            desktopNotification = OscCommandPolicy.fromWire(
                prefs.getString("osc9_policy_desktop", null),
                defaultPolicy.desktopNotification
            ),
            sleep9_1 = OscCommandPolicy.fromWire(prefs.getString("osc9_policy_9_1", null), defaultPolicy.sleep9_1),
            messageBox9_2 = OscCommandPolicy.fromWire(
                prefs.getString("osc9_policy_9_2", null),
                defaultPolicy.messageBox9_2
            ),
            tabTitle9_3 = OscCommandPolicy.fromWire(
                prefs.getString("osc9_policy_9_3", null),
                defaultPolicy.tabTitle9_3
            ),
            progress9_4 = OscCommandPolicy.fromWire(
                prefs.getString("osc9_policy_9_4", null),
                defaultPolicy.progress9_4
            ),
            waitKey9_5 = OscCommandPolicy.fromWire(prefs.getString("osc9_policy_9_5", null), defaultPolicy.waitKey9_5),
            runMacro9_6 = OscCommandPolicy.fromWire(
                prefs.getString("osc9_policy_9_6", null),
                defaultPolicy.runMacro9_6
            ),
            cwd9_9 = OscCommandPolicy.fromWire(prefs.getString("osc9_policy_9_9", null), defaultPolicy.cwd9_9),
            xtermEmulation9_10 = OscCommandPolicy.fromWire(
                prefs.getString("osc9_policy_9_10", null),
                defaultPolicy.xtermEmulation9_10
            ),
            comment9_11 = OscCommandPolicy.fromWire(
                prefs.getString("osc9_policy_9_11", null),
                defaultPolicy.comment9_11
            ),
            promptStart9_12 = OscCommandPolicy.fromWire(
                prefs.getString("osc9_policy_9_12", null),
                defaultPolicy.promptStart9_12
            )
        )
        val dec2034Policy = OscCommandPolicy.fromWire(prefs.getString("dec2034_policy", null), OscCommandPolicy.ALLOW)
        val dec2034MaxLines = prefs.getInt("dec2034_max_lines", 500).coerceIn(50, 5000)
        return TerminalNotificationConfig(
            popupEnabled = prefs.getBoolean("popup_enabled", true),
            vibrateEnabled = prefs.getBoolean("vibrate_enabled", true),
            soundEnabled = prefs.getBoolean("sound_enabled", true),
            osc9Enabled = prefs.getBoolean("osc9_enabled", true),
            osc99Enabled = prefs.getBoolean("osc99_enabled", true),
            osc777Enabled = prefs.getBoolean("osc777_enabled", true),
            osc7501Enabled = osc7501,
            osc7501Notifications = osc7501,
            osc133CommandAlertsEnabled = osc133,
            osc133Notifications = osc133,
            osc8HyperlinksEnabled = prefs.getBoolean("osc8_hyperlinks_enabled", true),
            osc52ClipboardWriteEnabled = prefs.getBoolean("osc52_clipboard_enabled", true),
            osc52ClipboardReadPromptEnabled = osc52Read,
            osc52ReadPromptEnabled = osc52Read,
            osc88ResumePromptEnabled = prefs.getBoolean("osc88_resume_prompt_enabled", true),
            osc52MaxBytes = prefs.getInt("osc52_max_bytes", 1024 * 1024),
            displayMode = mode,
            speakerBellEnabled = prefs.getBoolean("speaker_bell_enabled", true),
            vibrateOnBell = prefs.getBoolean("vibrate_on_bell", true),
            bellFrequencyHz = prefs.getInt("bell_frequency_hz", 880),
            commandMenuRequiresCtrl = prefs.getBoolean("cmd_menu_req_ctrl", true),
            commandMenuShortcutKey = prefs.getString("cmd_menu_key", "P") ?: "P",
            osc9PolicyConfig = loadedOsc9Policy,
            decMode2034Policy = dec2034Policy,
            decMode2034MaxLines = dec2034MaxLines,
            flagSecureEnabled = prefs.getBoolean("flag_secure_enabled", false),
            biometricKeyGateEnabled = prefs.getBoolean("biometric_key_gate_enabled", false)
        )
    }

    fun saveConfig(context: Context, config: TerminalNotificationConfig) {
        with(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()) {
            putBoolean("popup_enabled", config.popupEnabled)
            putBoolean("vibrate_enabled", config.vibrateEnabled)
            putBoolean("sound_enabled", config.soundEnabled)
            putBoolean("osc9_enabled", config.osc9Enabled)
            putBoolean("osc99_enabled", config.osc99Enabled)
            putBoolean("osc777_enabled", config.osc777Enabled)
            putBoolean("osc7501_enabled", config.osc7501Notifications)
            putBoolean("osc133_alerts_enabled", config.osc133Notifications)
            putBoolean("osc8_hyperlinks_enabled", config.osc8HyperlinksEnabled)
            putBoolean("osc52_clipboard_enabled", config.osc52ClipboardWriteEnabled)
            putBoolean("osc52_read_prompt_enabled", config.osc52ReadPromptEnabled)
            putBoolean("osc88_resume_prompt_enabled", config.osc88ResumePromptEnabled)
            putInt("osc52_max_bytes", config.osc52MaxBytes)
            putString("display_mode", config.displayMode.name)
            putBoolean("speaker_bell_enabled", config.speakerBellEnabled)
            putBoolean("vibrate_on_bell", config.vibrateOnBell)
            putInt("bell_frequency_hz", config.bellFrequencyHz)
            putBoolean("cmd_menu_req_ctrl", config.commandMenuRequiresCtrl)
            putString("cmd_menu_key", config.commandMenuShortcutKey)
            putString("osc9_policy_desktop", config.osc9PolicyConfig.desktopNotification.wireName)
            putString("osc9_policy_9_1", config.osc9PolicyConfig.sleep9_1.wireName)
            putString("osc9_policy_9_2", config.osc9PolicyConfig.messageBox9_2.wireName)
            putString("osc9_policy_9_3", config.osc9PolicyConfig.tabTitle9_3.wireName)
            putString("osc9_policy_9_4", config.osc9PolicyConfig.progress9_4.wireName)
            putString("osc9_policy_9_5", config.osc9PolicyConfig.waitKey9_5.wireName)
            putString("osc9_policy_9_6", config.osc9PolicyConfig.runMacro9_6.wireName)
            putString("osc9_policy_9_9", config.osc9PolicyConfig.cwd9_9.wireName)
            putString("osc9_policy_9_10", config.osc9PolicyConfig.xtermEmulation9_10.wireName)
            putString("osc9_policy_9_11", config.osc9PolicyConfig.comment9_11.wireName)
            putString("osc9_policy_9_12", config.osc9PolicyConfig.promptStart9_12.wireName)
            putString("dec2034_policy", config.decMode2034Policy.wireName)
            putInt("dec2034_max_lines", config.decMode2034MaxLines)
            putBoolean("flag_secure_enabled", config.flagSecureEnabled)
            putBoolean("biometric_key_gate_enabled", config.biometricKeyGateEnabled)
            apply()
        }
    }

    fun isOscEnabled(config: TerminalNotificationConfig, oscCode: Int): Boolean = when (oscCode) {
        9 -> config.osc9Enabled
        99 -> config.osc99Enabled
        777 -> config.osc777Enabled
        7501 -> config.osc7501Enabled && config.osc7501Notifications
        133 -> config.osc133CommandAlertsEnabled && config.osc133Notifications
        8 -> config.osc8HyperlinksEnabled
        52 -> config.osc52ClipboardWriteEnabled
        else -> true
    }

    fun copyToSystemClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
    }

    fun readSystemClipboard(context: Context?): String {
        if (context == null) return ""
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val item = clipboard?.primaryClip?.getItemAt(0)
            item?.coerceToText(context)?.toString() ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    fun openExternalUri(context: Context, rawUri: String) {
        try {
            val parsed = Uri.parse(rawUri)
            val scheme = parsed.scheme?.lowercase() ?: ""
            if (scheme !in listOf("http", "https", "mailto")) {
                Toast.makeText(context, "Blocked unsafe URI scheme: $scheme", Toast.LENGTH_SHORT).show()
                return
            }
            val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Unable to open link: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun postSystemNotification(
        context: Context,
        notification: TerminalOscNotification,
        config: TerminalNotificationConfig
    ) {
        if (!isOscEnabled(config, notification.oscCode)) return
        if (config.displayMode == NotificationDisplayMode.IN_APP_BANNER) return

        // Phase 20 deduplication: suppress legacy OSC 9/777/99 when OSC 7501 is actively reporting on the same tab
        if (notification.oscCode == 7501) {
            markOsc7501ActiveForTab(notification.tabId, notification.timestamp)
        } else if (shouldSuppressLegacyOscNotification(
                notification.oscCode,
                notification.tabId,
                notification.timestamp
            )
        ) {
            return
        }

        ensureChannelsCreated(context)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val tapIntent = if (!notification.uri.isNullOrBlank()) {
            Intent(Intent.ACTION_VIEW, Uri.parse(notification.uri))
        } else {
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (notification.tabId.isNotBlank()) {
                    putExtra("extra_focus_tab_id", notification.tabId)
                }
            }
        }

        val pendingIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationIdGenerator.incrementAndGet(),
            tapIntent,
            pendingIntentFlags
        )

        val channelId = when {
            notification.oscCode == 52 -> CHANNEL_ID_CLIPBOARD
            notification.oscCode == 7501 && notification.isErrorState -> CHANNEL_ADE_NEEDS_YOU
            notification.oscCode == 7501 && notification.isTaskCompletion -> CHANNEL_ADE_FINISHED
            else -> CHANNEL_ID_ALERTS
        }

        val priority = if (notification.oscCode == 52) {
            NotificationCompat.PRIORITY_LOW
        } else {
            NotificationCompat.PRIORITY_HIGH
        }

        val sessionLabel = notification.sessionTitle?.ifBlank { "Terminal" } ?: "Terminal"

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("[$sessionLabel] ${notification.title}")
            .setContentText(notification.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notification.message))
            .setPriority(priority)
            .setGroup("ade_host_${notification.hostId.ifBlank { "local" }}")
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        try {
            NotificationManagerCompat.from(context).notify(
                notificationIdGenerator.incrementAndGet(),
                builder.build()
            )
        } catch (_: SecurityException) {
            // Permission not granted
        }
    }
}

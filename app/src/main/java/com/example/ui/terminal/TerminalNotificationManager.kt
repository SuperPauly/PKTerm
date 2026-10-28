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
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.kitty.Osc9PolicyConfig
import com.example.kitty.OscCommandPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Represents a parsed terminal escape notification or event from:
 * - OSC 9 (`ESC ] 9 ; message ST`)
 * - OSC 99 (`ESC ] 99 ; metadata ; payload ST` - Kitty notification protocol)
 * - OSC 777 (`ESC ] 777 ; notify ; title ; body ST`)
 * - OSC 52 (`ESC ] 52 ; c ; base64 ST` - Clipboard sync with optional notification)
 */
enum class OscAlertCategory(val channelId: String, val displayName: String) {
    LONG_RUNNING_TASK_COMPLETION(
        channelId = TerminalNotificationManager.CHANNEL_LONG_RUNNING_TASK,
        displayName = "Long-running Task Completion"
    ),
    SYSTEM_OSC_ERROR_STATE(
        channelId = TerminalNotificationManager.CHANNEL_SYSTEM_OSC_ERROR,
        displayName = "System/OSC Error States"
    ),
    GENERAL_OSC_ALERT(
        channelId = TerminalNotificationManager.CHANNEL_POPUP_HIGH,
        displayName = "Terminal Alerts & OSC Notifications"
    )
}

data class TerminalOscNotification(
    val oscCode: Int,
    val title: String,
    val message: String,
    val uri: String? = null,
    val clipboardText: String? = null,
    val sessionTitle: String? = null,
    val tabId: String? = null,
    val isErrorState: Boolean = false,
    val isTaskCompletion: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * User-configurable settings for terminal notifications, sounds, OSC 9 policies, and Ctrl+P shortcut.
 * Users can enable Pop-up, Vibrate, and Sound individually or in any combination of all three.
 */
data class TerminalNotificationConfig(
    val popupEnabled: Boolean = true,
    val vibrateEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val speakerBellEnabled: Boolean = true,
    val vibrateOnBell: Boolean = true,
    val bellFrequencyHz: Int = 880,
    val osc52ClipboardNotifications: Boolean = true,
    val osc52ReadPromptEnabled: Boolean = true,
    val osc8HyperlinkNotifications: Boolean = false,
    val osc7501Notifications: Boolean = true,
    val osc133Notifications: Boolean = true,
    val osc88ResumePromptEnabled: Boolean = true,
    val osc9PolicyConfig: Osc9PolicyConfig = Osc9PolicyConfig(),
    val commandMenuShortcutKey: String = "P",
    val commandMenuRequiresCtrl: Boolean = true
)

object TerminalNotificationManager {
    private const val PREFS_NAME = "kittyssh_notification_prefs"
    private const val KEY_POPUP = "notif_popup_enabled"
    private const val KEY_VIBRATE = "notif_vibrate_enabled"
    private const val KEY_SOUND = "notif_sound_enabled"
    private const val KEY_SPEAKER_BELL = "speaker_bell_enabled"
    private const val KEY_VIBRATE_BELL = "vibrate_on_bell"
    private const val KEY_BELL_FREQ = "bell_frequency_hz"
    private const val KEY_OSC52_NOTIF = "osc52_clipboard_notif"
    private const val KEY_OSC52_READ_PROMPT = "osc52_read_prompt"
    private const val KEY_OSC8_NOTIF = "osc8_hyperlink_notif"
    private const val KEY_OSC7501_NOTIF = "osc7501_status_notif"
    private const val KEY_OSC133_NOTIF = "osc133_command_notif"
    private const val KEY_OSC88_PROMPT = "osc88_resume_prompt"
    private const val KEY_OSC9_NOTIF_POLICY = "osc9_policy_notif"
    private const val KEY_OSC9_1_POLICY = "osc9_policy_sleep_1"
    private const val KEY_OSC9_2_POLICY = "osc9_policy_msgbox_2"
    private const val KEY_OSC9_3_POLICY = "osc9_policy_title_3"
    private const val KEY_OSC9_4_POLICY = "osc9_policy_progress_4"
    private const val KEY_OSC9_5_POLICY = "osc9_policy_waitkey_5"
    private const val KEY_OSC9_6_POLICY = "osc9_policy_macro_6"
    private const val KEY_OSC9_9_POLICY = "osc9_policy_cwd_9"
    private const val KEY_OSC9_10_POLICY = "osc9_policy_xterm_10"
    private const val KEY_OSC9_11_POLICY = "osc9_policy_comment_11"
    private const val KEY_OSC9_12_POLICY = "osc9_policy_prompt_12"
    private const val KEY_CMD_SHORTCUT_KEY = "cmd_menu_shortcut_key"
    private const val KEY_CMD_SHORTCUT_CTRL = "cmd_menu_shortcut_ctrl"
    private const val KEY_INIT_NOTIF_PERM_REQUESTED = "init_session_notif_perm_requested"

    const val CHANNEL_LONG_RUNNING_TASK = "kittyssh_channel_long_task_completion"
    const val CHANNEL_SYSTEM_OSC_ERROR = "kittyssh_channel_system_osc_error"
    const val CHANNEL_POPUP_HIGH = "kittyssh_terminal_alerts_high"
    const val CHANNEL_SILENT_BANNER = "kittyssh_terminal_alerts_silent"

    private val notificationIdGenerator = AtomicInteger(5000)

    private val _configFlow = MutableStateFlow(TerminalNotificationConfig())
    val configFlow: StateFlow<TerminalNotificationConfig> = _configFlow.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(true)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    private val _latestInAppAlert = MutableStateFlow<TerminalOscNotification?>(null)
    val latestInAppAlert: StateFlow<TerminalOscNotification?> = _latestInAppAlert.asStateFlow()

    private val _notificationHistory = MutableStateFlow<List<TerminalOscNotification>>(emptyList())
    val notificationHistory: StateFlow<List<TerminalOscNotification>> = _notificationHistory.asStateFlow()

    @Volatile
    private var lastDispatchedSignature: String = ""
    @Volatile
    private var lastDispatchedAtMs: Long = 0L

    fun setAppInForeground(inForeground: Boolean) {
        _isAppInForeground.value = inForeground
    }

    /**
     * Checks whether Android 13+ (`TIRAMISU`) `POST_NOTIFICATIONS` permission is currently granted.
     */
    fun isPostNotificationsGranted(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    /**
     * Returns true on Android 13+ when the user first initiates an SSH session and
     * `POST_NOTIFICATIONS` has not been granted or requested on session initiation yet.
     */
    fun shouldRequestNotificationPermissionOnSessionInit(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (isPostNotificationsGranted(context)) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return !prefs.getBoolean(KEY_INIT_NOTIF_PERM_REQUESTED, false)
    }

    fun markNotificationPermissionRequestedOnSessionInit(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_INIT_NOTIF_PERM_REQUESTED, true)
            .apply()
    }

    private fun parsePolicyPref(raw: String?, default: OscCommandPolicy): OscCommandPolicy {
        if (raw.isNullOrBlank()) return default
        return OscCommandPolicy.entries.find { it.name.equals(raw, ignoreCase = true) } ?: default
    }

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val defaultOsc9 = Osc9PolicyConfig()
        _configFlow.value = TerminalNotificationConfig(
            popupEnabled = prefs.getBoolean(KEY_POPUP, true),
            vibrateEnabled = prefs.getBoolean(KEY_VIBRATE, true),
            soundEnabled = prefs.getBoolean(KEY_SOUND, true),
            speakerBellEnabled = prefs.getBoolean(KEY_SPEAKER_BELL, true),
            vibrateOnBell = prefs.getBoolean(KEY_VIBRATE_BELL, true),
            bellFrequencyHz = prefs.getInt(KEY_BELL_FREQ, 880).coerceIn(300, 2400),
            osc52ClipboardNotifications = prefs.getBoolean(KEY_OSC52_NOTIF, true),
            osc52ReadPromptEnabled = prefs.getBoolean(KEY_OSC52_READ_PROMPT, true),
            osc8HyperlinkNotifications = prefs.getBoolean(KEY_OSC8_NOTIF, false),
            osc7501Notifications = prefs.getBoolean(KEY_OSC7501_NOTIF, true),
            osc133Notifications = prefs.getBoolean(KEY_OSC133_NOTIF, true),
            osc88ResumePromptEnabled = prefs.getBoolean(KEY_OSC88_PROMPT, true),
            osc9PolicyConfig = Osc9PolicyConfig(
                desktopNotification = parsePolicyPref(prefs.getString(KEY_OSC9_NOTIF_POLICY, null), defaultOsc9.desktopNotification),
                sleep9_1 = parsePolicyPref(prefs.getString(KEY_OSC9_1_POLICY, null), defaultOsc9.sleep9_1),
                messageBox9_2 = parsePolicyPref(prefs.getString(KEY_OSC9_2_POLICY, null), defaultOsc9.messageBox9_2),
                tabTitle9_3 = parsePolicyPref(prefs.getString(KEY_OSC9_3_POLICY, null), defaultOsc9.tabTitle9_3),
                progress9_4 = parsePolicyPref(prefs.getString(KEY_OSC9_4_POLICY, null), defaultOsc9.progress9_4),
                waitKey9_5 = parsePolicyPref(prefs.getString(KEY_OSC9_5_POLICY, null), defaultOsc9.waitKey9_5),
                runMacro9_6 = parsePolicyPref(prefs.getString(KEY_OSC9_6_POLICY, null), defaultOsc9.runMacro9_6),
                cwd9_9 = parsePolicyPref(prefs.getString(KEY_OSC9_9_POLICY, null), defaultOsc9.cwd9_9),
                xtermEmulation9_10 = parsePolicyPref(prefs.getString(KEY_OSC9_10_POLICY, null), defaultOsc9.xtermEmulation9_10),
                comment9_11 = parsePolicyPref(prefs.getString(KEY_OSC9_11_POLICY, null), defaultOsc9.comment9_11),
                promptStart9_12 = parsePolicyPref(prefs.getString(KEY_OSC9_12_POLICY, null), defaultOsc9.promptStart9_12)
            ),
            commandMenuShortcutKey = (prefs.getString(KEY_CMD_SHORTCUT_KEY, "P") ?: "P").uppercase().take(1).ifEmpty { "P" },
            commandMenuRequiresCtrl = prefs.getBoolean(KEY_CMD_SHORTCUT_CTRL, true)
        )
        ensureNotificationChannels(context)
    }

    fun getConfig(context: Context): TerminalNotificationConfig {
        return _configFlow.value
    }

    fun updateConfig(
        context: Context,
        popupEnabled: Boolean? = null,
        vibrateEnabled: Boolean? = null,
        soundEnabled: Boolean? = null,
        speakerBellEnabled: Boolean? = null,
        vibrateOnBell: Boolean? = null,
        bellFrequencyHz: Int? = null,
        osc52ClipboardNotifications: Boolean? = null,
        osc52ReadPromptEnabled: Boolean? = null,
        osc8HyperlinkNotifications: Boolean? = null,
        osc7501Notifications: Boolean? = null,
        osc133Notifications: Boolean? = null,
        osc88ResumePromptEnabled: Boolean? = null,
        osc9PolicyConfig: Osc9PolicyConfig? = null,
        commandMenuShortcutKey: String? = null,
        commandMenuRequiresCtrl: Boolean? = null
    ) {
        val cur = _configFlow.value
        val nextKey = (commandMenuShortcutKey ?: cur.commandMenuShortcutKey).trim().uppercase().take(1).ifEmpty { "P" }
        val updatedOsc9 = osc9PolicyConfig ?: cur.osc9PolicyConfig
        val updated = cur.copy(
            popupEnabled = popupEnabled ?: cur.popupEnabled,
            vibrateEnabled = vibrateEnabled ?: cur.vibrateEnabled,
            soundEnabled = soundEnabled ?: cur.soundEnabled,
            speakerBellEnabled = speakerBellEnabled ?: cur.speakerBellEnabled,
            vibrateOnBell = vibrateOnBell ?: cur.vibrateOnBell,
            bellFrequencyHz = (bellFrequencyHz ?: cur.bellFrequencyHz).coerceIn(300, 2400),
            osc52ClipboardNotifications = osc52ClipboardNotifications ?: cur.osc52ClipboardNotifications,
            osc52ReadPromptEnabled = osc52ReadPromptEnabled ?: cur.osc52ReadPromptEnabled,
            osc8HyperlinkNotifications = osc8HyperlinkNotifications ?: cur.osc8HyperlinkNotifications,
            osc7501Notifications = osc7501Notifications ?: cur.osc7501Notifications,
            osc133Notifications = osc133Notifications ?: cur.osc133Notifications,
            osc88ResumePromptEnabled = osc88ResumePromptEnabled ?: cur.osc88ResumePromptEnabled,
            osc9PolicyConfig = updatedOsc9,
            commandMenuShortcutKey = nextKey,
            commandMenuRequiresCtrl = commandMenuRequiresCtrl ?: cur.commandMenuRequiresCtrl
        )
        _configFlow.value = updated

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_POPUP, updated.popupEnabled)
            .putBoolean(KEY_VIBRATE, updated.vibrateEnabled)
            .putBoolean(KEY_SOUND, updated.soundEnabled)
            .putBoolean(KEY_SPEAKER_BELL, updated.speakerBellEnabled)
            .putBoolean(KEY_VIBRATE_BELL, updated.vibrateOnBell)
            .putInt(KEY_BELL_FREQ, updated.bellFrequencyHz)
            .putBoolean(KEY_OSC52_NOTIF, updated.osc52ClipboardNotifications)
            .putBoolean(KEY_OSC52_READ_PROMPT, updated.osc52ReadPromptEnabled)
            .putBoolean(KEY_OSC8_NOTIF, updated.osc8HyperlinkNotifications)
            .putBoolean(KEY_OSC7501_NOTIF, updated.osc7501Notifications)
            .putBoolean(KEY_OSC133_NOTIF, updated.osc133Notifications)
            .putBoolean(KEY_OSC88_PROMPT, updated.osc88ResumePromptEnabled)
            .putString(KEY_OSC9_NOTIF_POLICY, updatedOsc9.desktopNotification.name)
            .putString(KEY_OSC9_1_POLICY, updatedOsc9.sleep9_1.name)
            .putString(KEY_OSC9_2_POLICY, updatedOsc9.messageBox9_2.name)
            .putString(KEY_OSC9_3_POLICY, updatedOsc9.tabTitle9_3.name)
            .putString(KEY_OSC9_4_POLICY, updatedOsc9.progress9_4.name)
            .putString(KEY_OSC9_5_POLICY, updatedOsc9.waitKey9_5.name)
            .putString(KEY_OSC9_6_POLICY, updatedOsc9.runMacro9_6.name)
            .putString(KEY_OSC9_9_POLICY, updatedOsc9.cwd9_9.name)
            .putString(KEY_OSC9_10_POLICY, updatedOsc9.xtermEmulation9_10.name)
            .putString(KEY_OSC9_11_POLICY, updatedOsc9.comment9_11.name)
            .putString(KEY_OSC9_12_POLICY, updatedOsc9.promptStart9_12.name)
            .putString(KEY_CMD_SHORTCUT_KEY, updated.commandMenuShortcutKey)
            .putBoolean(KEY_CMD_SHORTCUT_CTRL, updated.commandMenuRequiresCtrl)
            .apply()
    }

    fun dismissInAppAlert() {
        _latestInAppAlert.value = null
    }

    /**
     * Categorizes an incoming OSC notification into one of the distinct Android NotificationChannel categories:
     * - [OscAlertCategory.SYSTEM_OSC_ERROR_STATE] ('System/OSC Error States')
     * - [OscAlertCategory.LONG_RUNNING_TASK_COMPLETION] ('Long-running Task Completion')
     * - [OscAlertCategory.GENERAL_OSC_ALERT] ('Terminal Alerts & OSC Notifications')
     */
    fun resolveAlertCategory(event: TerminalOscNotification): OscAlertCategory {
        if (event.isErrorState) {
            return OscAlertCategory.SYSTEM_OSC_ERROR_STATE
        }
        if (event.isTaskCompletion) {
            return OscAlertCategory.LONG_RUNNING_TASK_COMPLETION
        }

        val combinedText = "${event.title} ${event.message}".lowercase()
        val looksLikeErrorOrBlocked = combinedText.contains("error") ||
            combinedText.contains("failed") ||
            combinedText.contains("blocked") ||
            combinedText.contains("input needed") ||
            combinedText.contains("permission") ||
            combinedText.contains("denied") ||
            combinedText.contains("critical") ||
            (combinedText.contains("exit ") && !combinedText.contains("exit 0") && !combinedText.contains("exit code 0"))

        if (looksLikeErrorOrBlocked && event.oscCode in setOf(9, 99, 777, 7501, 133, 1337)) {
            return OscAlertCategory.SYSTEM_OSC_ERROR_STATE
        }

        val looksLikeCompletion = event.oscCode == 133 ||
            (event.oscCode == 7501 && combinedText.contains("completed")) ||
            combinedText.contains("completed") ||
            combinedText.contains("finished") ||
            combinedText.contains("succeeded") ||
            combinedText.contains("done")

        if (looksLikeCompletion && event.oscCode in setOf(9, 99, 777, 7501, 133)) {
            return OscAlertCategory.LONG_RUNNING_TASK_COMPLETION
        }

        return OscAlertCategory.GENERAL_OSC_ALERT
    }

    fun resolveChannelId(
        event: TerminalOscNotification,
        cfg: TerminalNotificationConfig = _configFlow.value,
        fromBackgroundMonitor: Boolean = !_isAppInForeground.value
    ): String {
        val isHighPriorityBackgroundOsc = fromBackgroundMonitor && event.oscCode in setOf(9, 99, 777, 7501, 133, 1337)
        if (!cfg.popupEnabled && !isHighPriorityBackgroundOsc) {
            return CHANNEL_SILENT_BANNER
        }
        return resolveAlertCategory(event).channelId
    }

    /**
     * Dispatches a terminal notification with the user's configured mixture of:
     * 1. Pop-up (In-app heads-up banner + Android system high-importance heads-up notification)
     * 2. Vibrate (Haptic pulse sequence)
     * 3. Noise / Sound (Synthesized speaker chime played through Android device speakers)
     *
     * When the application is in the background (`fromBackgroundMonitor == true` or `!isAppInForeground.value`),
     * OSC 9, 99, 777, 7501, and 133 codes automatically post a high-priority Android system notification
     * using the appropriate 'Long-running Task Completion' or 'System/OSC Error States' channel.
     */
    fun dispatchNotification(
        context: Context?,
        event: TerminalOscNotification,
        fromBackgroundMonitor: Boolean = !_isAppInForeground.value
    ) {
        val cfg = _configFlow.value

        // Deduplicate rapid duplicate dispatches between foreground callback and background service
        val now = System.currentTimeMillis()
        val sig = "${event.oscCode}|${event.title}|${event.message}|${event.clipboardText}"
        synchronized(this) {
            if (sig == lastDispatchedSignature && (now - lastDispatchedAtMs) < 250L) {
                return
            }
            lastDispatchedSignature = sig
            lastDispatchedAtMs = now
        }

        // Filter optional OSC 52, OSC 8, OSC 7501, or OSC 133 notifications if disabled
        if (event.oscCode == 52 && !cfg.osc52ClipboardNotifications && event.clipboardText != null) {
            copyToSystemClipboard(context, event.clipboardText)
            return
        }
        if (event.oscCode == 8 && !cfg.osc8HyperlinkNotifications) {
            return
        }
        if (event.oscCode == 7501 && !cfg.osc7501Notifications) {
            return
        }
        if (event.oscCode == 133 && !cfg.osc133Notifications) {
            return
        }

        // If OSC 52 carries clipboard data (or empty string to clear), apply to Android clipboard
        if (event.clipboardText != null) {
            copyToSystemClipboard(context, event.clipboardText)
            if (event.clipboardText.isEmpty() && !cfg.osc52ClipboardNotifications) {
                return
            }
        }

        // Record in history
        _notificationHistory.value = (listOf(event) + _notificationHistory.value).take(50)

        val shouldForceBackgroundSystemNotification =
            fromBackgroundMonitor && event.oscCode in setOf(9, 99, 777, 7501, 133, 1337)

        // 1. Pop-up (in-app popup overlay when focused + Android system notification when unfocused for OSC 9)
        if (cfg.popupEnabled || shouldForceBackgroundSystemNotification) {
            if (_isAppInForeground.value && cfg.popupEnabled) {
                _latestInAppAlert.value = event
            }
            val shouldPostSystemNotification = if (event.oscCode == 9 || event.oscCode == 7501) {
                !_isAppInForeground.value || fromBackgroundMonitor
            } else {
                true
            }
            if (context != null && shouldPostSystemNotification) {
                postAndroidSystemNotification(
                    context = context,
                    event = event,
                    cfg = cfg,
                    fromBackgroundMonitor = fromBackgroundMonitor
                )
            }
        }

        // 2. Vibrate
        if (cfg.vibrateEnabled && context != null) {
            TerminalSoundPlayer.triggerVibration(context, durationMs = 140L)
        }

        // 3. Sound / Noise out of Android device speakers
        if (cfg.soundEnabled) {
            TerminalSoundPlayer.playNotificationChimeAsync()
        }
    }

    fun readSystemClipboard(context: Context?): String {
        if (context == null) return ""
        return try {
            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
            val clip = cb.primaryClip ?: return ""
            if (clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(context)?.toString() ?: ""
            } else {
                ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun copyToSystemClipboard(context: Context?, text: String) {
        if (context == null) return
        try {
            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            if (text.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                cb.clearPrimaryClip()
            } else {
                cb.setPrimaryClip(ClipData.newPlainText("KittySSH OSC 52", text))
            }
        } catch (_: Exception) {
        }
    }

    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val longRunningTaskChannel = NotificationChannel(
                CHANNEL_LONG_RUNNING_TASK,
                "Long-running Task Completion",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts when long-running commands (OSC 133;D), builds, or AI agent tasks (OSC 7501, 9, 99, 777) finish running."
                enableVibration(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }

            val systemOscErrorChannel = NotificationChannel(
                CHANNEL_SYSTEM_OSC_ERROR,
                "System/OSC Error States",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts for OSC 7501 blocked/error states, non-zero command exits, and urgent OSC 9/99/777 error alerts."
                enableVibration(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }

            val highChannel = NotificationChannel(
                CHANNEL_POPUP_HIGH,
                "Terminal Alerts & OSC Notifications",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Pop-up notifications triggered by remote SSH sessions (OSC 9, 99, 777, 52)."
                enableVibration(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }

            val silentChannel = NotificationChannel(
                CHANNEL_SILENT_BANNER,
                "Terminal Silent Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Silent notifications triggered by remote SSH sessions."
                setSound(null, null)
                enableVibration(false)
            }

            nm.createNotificationChannels(
                listOf(
                    longRunningTaskChannel,
                    systemOscErrorChannel,
                    highChannel,
                    silentChannel
                )
            )
        }
    }

    private fun postAndroidSystemNotification(
        context: Context,
        event: TerminalOscNotification,
        cfg: TerminalNotificationConfig,
        fromBackgroundMonitor: Boolean = false
    ) {
        try {
            if (!isPostNotificationsGranted(context)) return

            ensureNotificationChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val targetIntent = if (!event.uri.isNullOrBlank()) {
                Intent(Intent.ACTION_VIEW, Uri.parse(event.uri)).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
            } else {
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    event.tabId?.let { putExtra("target_tab_id", it) }
                }
            }

            val pendingIntent = PendingIntent.getActivity(
                context,
                notificationIdGenerator.incrementAndGet(),
                targetIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val category = resolveAlertCategory(event)
            val channelId = resolveChannelId(event, cfg, fromBackgroundMonitor)
            val androidCategory = when (category) {
                OscAlertCategory.SYSTEM_OSC_ERROR_STATE -> NotificationCompat.CATEGORY_ERROR
                OscAlertCategory.LONG_RUNNING_TASK_COMPLETION -> NotificationCompat.CATEGORY_STATUS
                OscAlertCategory.GENERAL_OSC_ALERT -> NotificationCompat.CATEGORY_MESSAGE
            }
            val smallIcon = when (category) {
                OscAlertCategory.SYSTEM_OSC_ERROR_STATE -> android.R.drawable.stat_notify_error
                OscAlertCategory.LONG_RUNNING_TASK_COMPLETION -> android.R.drawable.stat_sys_download_done
                OscAlertCategory.GENERAL_OSC_ALERT -> android.R.drawable.ic_dialog_info
            }
            val effectiveTitle = if (!event.sessionTitle.isNullOrBlank() && !event.title.contains(event.sessionTitle)) {
                "[${event.sessionTitle}] ${event.title}"
            } else {
                event.title
            }

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(smallIcon)
                .setContentTitle(effectiveTitle)
                .setContentText(event.message)
                .setSubText(category.displayName)
                .setStyle(NotificationCompat.BigTextStyle().bigText(event.message))
                .setCategory(androidCategory)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setPriority(
                    if (fromBackgroundMonitor || cfg.popupEnabled || category == OscAlertCategory.SYSTEM_OSC_ERROR_STATE) {
                        NotificationCompat.PRIORITY_MAX
                    } else {
                        NotificationCompat.PRIORITY_DEFAULT
                    }
                )
                .setContentIntent(pendingIntent)

            if (!cfg.vibrateEnabled) {
                builder.setVibrate(LongArray(0))
            }

            nm.notify(notificationIdGenerator.incrementAndGet(), builder.build())
        } catch (_: Exception) {
        }
    }
}

package com.example.ui.terminal

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * Background NotificationManager Service that monitors active SSH terminal session state
 * for OSC 9, OSC 99, OSC 777, OSC 7501 (Program Status), and OSC 133 (Long-running Task Completion)
 * codes and dispatches high-priority Android system notifications across the dedicated
 * 'Long-running Task Completion' and 'System/OSC Error States' notification channels when
 * the application is in the background or unfocused.
 */
class OscNotificationMonitorService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var monitorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        TerminalNotificationManager.init(applicationContext)
        startMonitoringSessionOscEvents()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_MONITOR) {
            stopSelf()
            return START_NOT_STICKY
        }

        TerminalNotificationManager.ensureNotificationChannels(applicationContext)

        // If an explicit OSC event was forwarded via Intent, process it immediately
        if (intent?.action == ACTION_DISPATCH_OSC_EVENT) {
            val oscCode = intent.getIntExtra(EXTRA_OSC_CODE, 9)
            val title = intent.getStringExtra(EXTRA_TITLE) ?: "Terminal Alert (OSC $oscCode)"
            val message = intent.getStringExtra(EXTRA_MESSAGE) ?: ""
            val uri = intent.getStringExtra(EXTRA_URI)
            val clipboard = intent.getStringExtra(EXTRA_CLIPBOARD)
            val isErrorState = intent.getBooleanExtra(EXTRA_IS_ERROR_STATE, false)
            val isTaskCompletion = intent.getBooleanExtra(EXTRA_IS_TASK_COMPLETION, false)
            val sessionTitle = intent.getStringExtra(EXTRA_SESSION_TITLE)

            val event = TerminalOscNotification(
                oscCode = oscCode,
                title = title,
                message = message,
                uri = uri,
                clipboardText = clipboard,
                sessionTitle = sessionTitle,
                isErrorState = isErrorState,
                isTaskCompletion = isTaskCompletion
            )
            TerminalNotificationManager.dispatchNotification(
                context = applicationContext,
                event = event,
                fromBackgroundMonitor = true
            )
        }

        if (monitorJob?.isActive != true) {
            startMonitoringSessionOscEvents()
        }
        return START_STICKY
    }

    private fun startMonitoringSessionOscEvents() {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            sessionOscEventFlow.collect { event ->
                // When the app is in the background (or for high-priority OSC 9, 99, 777, 7501, 133 codes),
                // ensure the system notification is posted through the appropriate NotificationChannel.
                val inBackground = !TerminalNotificationManager.isAppInForeground.value
                if (inBackground || event.oscCode in MONITORED_OSC_CODES) {
                    TerminalNotificationManager.dispatchNotification(
                        context = applicationContext,
                        event = event,
                        fromBackgroundMonitor = inBackground
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_MONITOR = "com.example.ui.terminal.ACTION_START_OSC_MONITOR"
        const val ACTION_STOP_MONITOR = "com.example.ui.terminal.ACTION_STOP_OSC_MONITOR"
        const val ACTION_DISPATCH_OSC_EVENT = "com.example.ui.terminal.ACTION_DISPATCH_OSC_EVENT"

        const val EXTRA_OSC_CODE = "extra_osc_code"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_MESSAGE = "extra_message"
        const val EXTRA_URI = "extra_uri"
        const val EXTRA_CLIPBOARD = "extra_clipboard"
        const val EXTRA_SESSION_TITLE = "extra_session_title"
        const val EXTRA_IS_ERROR_STATE = "extra_is_error_state"
        const val EXTRA_IS_TASK_COMPLETION = "extra_is_task_completion"

        val MONITORED_OSC_CODES = setOf(9, 99, 777, 7501, 133, 1337, 52, 8)

        private val _sessionOscEventFlow = MutableSharedFlow<TerminalOscNotification>(
            extraBufferCapacity = 64
        )
        val sessionOscEventFlow: SharedFlow<TerminalOscNotification> = _sessionOscEventFlow.asSharedFlow()

        /**
         * Emits a session OSC notification event (`OSC 9`, `OSC 99`, `OSC 777`, `OSC 7501`, `OSC 133`, etc.)
         * to the monitor stream and ensures the Android system notification is dispatched.
         */
        fun emitSessionOscEvent(context: Context?, event: TerminalOscNotification) {
            _sessionOscEventFlow.tryEmit(event)
            TerminalNotificationManager.dispatchNotification(
                context = context?.applicationContext,
                event = event,
                fromBackgroundMonitor = !TerminalNotificationManager.isAppInForeground.value
            )
        }

        fun startServiceIfNeeded(context: Context) {
            try {
                val appCtx = context.applicationContext
                val intent = Intent(appCtx, OscNotificationMonitorService::class.java).apply {
                    action = ACTION_START_MONITOR
                }
                appCtx.startService(intent)
            } catch (_: Exception) {
                // In background-restricted or unit test environments, sessionOscEventFlow + direct dispatch still work
            }
        }

        fun stopServiceIfIdle(context: Context) {
            try {
                val appCtx = context.applicationContext
                val intent = Intent(appCtx, OscNotificationMonitorService::class.java).apply {
                    action = ACTION_STOP_MONITOR
                }
                appCtx.stopService(intent)
            } catch (_: Exception) {
            }
        }
    }
}

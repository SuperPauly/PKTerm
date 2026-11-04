package com.example.data.ssh

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity

/**
 * Foreground Service that keeps active SSH terminal sessions alive when the Android screen
 * goes to sleep or when VT-Neo is running in the background.
 *
 * Acquires:
 * 1. A partial CPU [PowerManager.WakeLock] (`PARTIAL_WAKE_LOCK`) so the kernel does not suspend
 *    SSH keep-alive timers or TCP sockets during Doze/screen-off.
 * 2. A high-performance [WifiManager.WifiLock] so Wi-Fi power saving does not drop idle SSH connections.
 */
class SshKeepAliveService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        // Always satisfy the startForegroundService() contract immediately in onCreate()
        promoteToForeground(1, "Active SSH session keep-alive")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val activeCount = intent?.getIntExtra(EXTRA_ACTIVE_COUNT, 0) ?: 0
        val summary = intent?.getStringExtra(EXTRA_SESSION_SUMMARY)
            ?.takeIf { it.isNotBlank() }
            ?: "${activeCount.coerceAtLeast(1)} active SSH session(s)"

        // Always call startForeground() first in onStartCommand before any stopSelf() branch
        // so Android never throws ForegroundServiceDidNotStartInTimeException
        promoteToForeground(activeCount.coerceAtLeast(1), summary)

        if (action == ACTION_STOP || activeCount <= 0) {
            isServiceActive = false
            releaseLocks()
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }.let {}
            stopSelf()
            return START_NOT_STICKY
        }

        isServiceActive = true
        acquireLocks()
        return START_STICKY
    }

    private fun promoteToForeground(activeCount: Int, summary: String) {
        val notification = buildForegroundNotification(activeCount, summary)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            // In unit test or restricted background environments, fallback safely
        }
    }

    /**
     * Android 14+ / 15+ Foreground Service timeout callback (`Service.onTimeout(int)`).
     * Gracefully releases CPU/Wi-Fi locks, posts a user-visible notification, and stops the service
     * without throwing a `ForegroundServiceDidNotStopInTimeException`.
     */
    override fun onTimeout(startId: Int) {
        handleForegroundServiceTimeout(startId)
    }

    /**
     * Android 15 (API 35) typed Foreground Service timeout callback (`Service.onTimeout(int, int)`).
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        handleForegroundServiceTimeout(startId)
    }

    internal fun handleForegroundServiceTimeout(startId: Int) {
        isServiceActive = false
        releaseLocks()
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val timeoutNotification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("VT-Neo Background Time Limit Reached")
                .setContentText("Android paused background keep-alive. Open VT-Neo to resume your SSH sessions.")
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            nm?.notify(NOTIFICATION_ID + 1, timeoutNotification)
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        } finally {
            stopSelf(startId)
        }
    }

    override fun onDestroy() {
        isServiceActive = false
        releaseLocks()
        super.onDestroy()
    }

    internal fun isWakeLockHeld(): Boolean = wakeLock?.isHeld == true

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "VT-Neo::SshSessionKeepAliveWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                // Hold wake lock for up to 4 hours per active session renewal
                wakeLock?.acquire(4 * 60 * 60 * 1000L)
            }
        } catch (_: Exception) {
        }

        try {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

                @Suppress("DEPRECATION")
                val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(lockMode, "VT-Neo::SshSessionWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    private fun buildForegroundNotification(activeCount: Int, summary: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentPendingIntent = PendingIntent.getActivity(this, 0, openAppIntent, pendingIntentFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("VT-Neo • $activeCount Connected Session${if (activeCount == 1) "" else "s"}")
            .setContentText("$summary (Keep-Alive & WakeLock Active)")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "vtneo_keep_alive_channel"
        const val NOTIFICATION_ID = 4101
        const val ACTION_START_OR_UPDATE = "com.example.data.ssh.KEEP_ALIVE_UPDATE"
        const val ACTION_STOP = "com.example.data.ssh.KEEP_ALIVE_STOP"
        const val EXTRA_ACTIVE_COUNT = "extra_active_count"
        const val EXTRA_SESSION_SUMMARY = "extra_session_summary"

        @Volatile
        private var isServiceActive: Boolean = false

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "SSH Background Keep-Alive",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps active SSH terminal connections alive while the screen is off or app is in the background."
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }

        fun updateKeepAliveState(context: Context, connectedTabs: List<SessionTab>) {
            try {
                val appCtx = context.applicationContext
                if (connectedTabs.isEmpty()) {
                    if (isServiceActive) {
                        isServiceActive = false
                        val stopIntent = Intent(appCtx, SshKeepAliveService::class.java).apply {
                            action = ACTION_STOP
                        }
                        appCtx.stopService(stopIntent)
                    }
                } else {
                    val summary = connectedTabs.joinToString(", ") { it.title }
                    val startIntent = Intent(appCtx, SshKeepAliveService::class.java).apply {
                        action = ACTION_START_OR_UPDATE
                        putExtra(EXTRA_ACTIVE_COUNT, connectedTabs.size)
                        putExtra(EXTRA_SESSION_SUMMARY, summary)
                    }
                    isServiceActive = true
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        appCtx.startForegroundService(startIntent)
                    } else {
                        appCtx.startService(startIntent)
                    }
                }
            } catch (_: Exception) {
                // Safe guard in unit test or background start restriction environments
            }
        }
    }
}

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
 * goes to sleep or when KittySSH is running in the background.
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
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            releaseLocks()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val activeCount = intent?.getIntExtra(EXTRA_ACTIVE_COUNT, 0) ?: 0
        if (activeCount <= 0) {
            releaseLocks()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val summary = intent?.getStringExtra(EXTRA_SESSION_SUMMARY)
            ?.takeIf { it.isNotBlank() }
            ?: "$activeCount active SSH session(s)"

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
        acquireLocks()
        return START_STICKY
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
        releaseLocks()
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val timeoutNotification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("KittySSH Background Time Limit Reached")
                .setContentText("Android paused background keep-alive. Open KittySSH to resume your SSH sessions.")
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
                    "KittySSH::SshSessionKeepAliveWakeLock"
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
                wifiLock = wm?.createWifiLock(lockMode, "KittySSH::SshSessionWifiLock")?.apply {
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
            .setContentTitle("KittySSH • $activeCount Connected Session${if (activeCount == 1) "" else "s"}")
            .setContentText("$summary (Keep-Alive & WakeLock Active)")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "kittyssh_keep_alive_channel"
        const val NOTIFICATION_ID = 4101
        const val ACTION_START_OR_UPDATE = "com.example.data.ssh.KEEP_ALIVE_UPDATE"
        const val ACTION_STOP = "com.example.data.ssh.KEEP_ALIVE_STOP"
        const val EXTRA_ACTIVE_COUNT = "extra_active_count"
        const val EXTRA_SESSION_SUMMARY = "extra_session_summary"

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
                    val stopIntent = Intent(appCtx, SshKeepAliveService::class.java).apply {
                        action = ACTION_STOP
                    }
                    appCtx.stopService(stopIntent)
                } else {
                    val summary = connectedTabs.joinToString(", ") { it.title }
                    val startIntent = Intent(appCtx, SshKeepAliveService::class.java).apply {
                        action = ACTION_START_OR_UPDATE
                        putExtra(EXTRA_ACTIVE_COUNT, connectedTabs.size)
                        putExtra(EXTRA_SESSION_SUMMARY, summary)
                    }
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

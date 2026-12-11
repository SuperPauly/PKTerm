package com.example.data.ssh

import android.content.Context
import android.content.Intent
import android.os.Build

/** Instance-owned keep-alive flag and starter; shared by SessionManager and [SshKeepAliveService] via the application. */
class SshKeepAliveController {
    @Volatile
    var isServiceActive: Boolean = false

    fun updateKeepAliveState(context: Context, connectedTabs: List<SessionTab>) {
        try {
            val appCtx = context.applicationContext
            if (connectedTabs.isEmpty()) stopIfActive(appCtx) else start(appCtx, connectedTabs)
        } catch (_: Exception) {
            // Safe guard in unit test or background start restriction environments
        }
    }

    private fun stopIfActive(appCtx: Context) {
        if (!isServiceActive) return
        isServiceActive = false
        appCtx.stopService(
            Intent(appCtx, SshKeepAliveService::class.java).apply { action = SshKeepAliveService.ACTION_STOP },
        )
    }

    private fun start(appCtx: Context, tabs: List<SessionTab>) {
        val startIntent = Intent(appCtx, SshKeepAliveService::class.java).apply {
            action = SshKeepAliveService.ACTION_START_OR_UPDATE
            putExtra(SshKeepAliveService.EXTRA_ACTIVE_COUNT, tabs.size)
            putExtra(SshKeepAliveService.EXTRA_SESSION_SUMMARY, tabs.joinToString(", ") { it.title })
        }
        isServiceActive = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appCtx.startForegroundService(startIntent)
        } else {
            appCtx.startService(startIntent)
        }
    }
}

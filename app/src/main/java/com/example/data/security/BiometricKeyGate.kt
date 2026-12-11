package com.example.data.security

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.view.Window
import android.view.WindowManager

/**
 * Security helper for Phase 18:
 * - Dynamically applies or clears [WindowManager.LayoutParams.FLAG_SECURE] on the activity window
 *   to prevent screenshots and Recents screen thumbnails from capturing sensitive terminal output.
 * - Provides a Biometric / Device-Credential confirmation gate before unlocking stored SSH private keys.
 */
class BiometricKeyGate {
    @Volatile
    private var lastVerifiedTimestampMs: Long = 0L

    /**
     * Returns true if the SSH private key gate is currently satisfied (either gate is disabled,
     * device has no lock screen configured, or user authenticated within [graceWindowMs]).
     */
    fun isKeyAccessAuthorized(
        gateEnabled: Boolean,
        deviceSecure: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        graceWindowMs: Long = DEFAULT_UNLOCK_GRACE_MS
    ): Boolean {
        if (!gateEnabled || !deviceSecure) return true
        val verifiedAt = lastVerifiedTimestampMs
        if (verifiedAt <= 0L) return false
        return (nowMs - verifiedAt) in 0..graceWindowMs
    }

    fun recordAuthenticationSuccess(nowMs: Long = System.currentTimeMillis()) {
        lastVerifiedTimestampMs = nowMs
    }

    fun lockNow() {
        lastVerifiedTimestampMs = 0L
    }

    companion object {
        private const val DEFAULT_UNLOCK_GRACE_MS = 5 * 60 * 1000L // 5 minutes

        /**
         * Applies or clears [WindowManager.LayoutParams.FLAG_SECURE] on [window].
         */
        fun applyWindowFlagSecure(window: Window?, enabled: Boolean) {
            if (window == null) return
            if (enabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

        /**
         * Returns true if the device has a secure lock screen (PIN, pattern, password, or biometric).
         */
        fun isDeviceSecure(context: Context?): Boolean =
            (context?.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceSecure == true

        /**
         * Builds an Android system credential confirmation intent (biometric / PIN / pattern)
         * when the device has a secure keyguard configured.
         */
        @Suppress("DEPRECATION")
        fun createCredentialConfirmationIntent(
            context: Context?,
            title: String = "Unlock SSH Key",
            description: String = "Verify your identity to use stored SSH private keys"
        ): Intent? {
            val km = context?.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            return km?.takeIf { it.isDeviceSecure }?.createConfirmDeviceCredentialIntent(title, description)
        }
    }
}

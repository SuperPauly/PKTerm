package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.example.data.security.BiometricKeyGate
import com.example.ui.terminal.terminalFonts
import com.example.ui.terminal.terminalNotifications
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        val database = (application as PkTermApplication).database
        applicationContext.terminalFonts.init(applicationContext)
        applicationContext.terminalNotifications.init(applicationContext)

        val sharedText = if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)
        } else {
            null
        }
        val focusTabId = intent?.getStringExtra("extra_focus_tab_id")

        setContent {
            val notificationConfig by applicationContext.terminalNotifications.configFlow.collectAsState()
            val typographyConfig by applicationContext.terminalFonts.configFlow.collectAsState()
            val baseDensity = androidx.compose.ui.platform.LocalDensity.current
            val scaledDensity = remember(baseDensity, typographyConfig.uiScalePreset) {
                androidx.compose.ui.unit.Density(
                    density = (baseDensity.density * typographyConfig.uiScalePreset.densityScale).coerceIn(0.5f, 4.5f),
                    fontScale = (baseDensity.fontScale * typographyConfig.uiScalePreset.fontScale).coerceIn(0.5f, 2.5f)
                )
            }
            LaunchedEffect(notificationConfig.flagSecureEnabled) {
                BiometricKeyGate.applyWindowFlagSecure(window, notificationConfig.flagSecureEnabled)
            }

            MyApplicationTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalTextToolbar provides SafeNoOpTextToolbar,
                    androidx.compose.ui.platform.LocalDensity provides scaledDensity
                ) {
                    VtNeoApp(
                        database = database,
                        initialSharedText = sharedText,
                        initialFocusTabId = focusTabId
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        applicationContext.terminalNotifications.setAppInForeground(true)
    }

    override fun onStop() {
        applicationContext.terminalNotifications.setAppInForeground(false)
        super.onStop()
    }
}

private object SafeNoOpTextToolbar : androidx.compose.ui.platform.TextToolbar {
    override val status: androidx.compose.ui.platform.TextToolbarStatus =
        androidx.compose.ui.platform.TextToolbarStatus.Hidden

    override fun showMenu(
        rect: androidx.compose.ui.geometry.Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {
        // Prevent competing Android FloatingActionMode instances on DecorView
    }

    override fun hide() {
        // No-op
    }
}

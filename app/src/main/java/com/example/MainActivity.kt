package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.example.data.db.AppDatabase
import com.example.data.security.BiometricKeyGate
import com.example.data.ssh.SessionManager
import com.example.theme.RainglowThemes
import com.example.ui.agents.AgentsScreen
import com.example.ui.editor.FedCodeEditorScreen
import com.example.ui.keys.KeyManagementScreen
import com.example.ui.menu.AppMenuScreen
import com.example.ui.orchestrator.OrchestratorScreen
import com.example.ui.sessions.SavedSessionsScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.sftp.SftpExplorerScreen
import com.example.ui.terminal.AgentNotificationActionReceiver
import com.example.ui.terminal.TerminalFontManager
import com.example.ui.terminal.TerminalNotificationManager
import com.example.ui.terminal.TerminalScreen
import com.example.ui.theme.MyApplicationTheme

enum class NavDestination(val label: String, val icon: ImageVector) {
    TERMINAL("Terminal", Icons.Default.Terminal),
    APP_MENU("Menu & Hub", Icons.Default.Menu),
    AGENTS("ADE Agents", Icons.Default.SmartToy),
    ORCHESTRATOR("Orchestrator Tree", Icons.Default.AccountTree),
    SFTP("SFTP Files", Icons.Default.Folder),
    SAVED_SESSIONS("Saved Sessions", Icons.Default.Lan),
    SERVERS("Host Keys", Icons.Default.Lock),
    KEYS("SSH Keys & Verification", Icons.Default.Key),
    SETTINGS("Settings", Icons.Default.Settings),
    MACROS("Macros", Icons.Default.PlayArrow)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Configure App Check with launch intent before any UI or Firebase operations
        com.example.core.configureAppCheck(this, intent)
        enableEdgeToEdge()

        val database = AppDatabase.getDatabase(applicationContext)
        TerminalFontManager.init(applicationContext)
        TerminalNotificationManager.init(applicationContext)

        val sharedText = if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)
        } else {
            null
        }
        val focusTabId = intent?.getStringExtra("extra_focus_tab_id")

        setContent {
            val notificationConfig by TerminalNotificationManager.configFlow.collectAsState()
            LaunchedEffect(notificationConfig.flagSecureEnabled) {
                BiometricKeyGate.applyWindowFlagSecure(window, notificationConfig.flagSecureEnabled)
            }

            MyApplicationTheme {
                KittySshApp(
                    database = database,
                    initialSharedText = sharedText,
                    initialFocusTabId = focusTabId
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        TerminalNotificationManager.setAppInForeground(true)
    }

    override fun onStop() {
        TerminalNotificationManager.setAppInForeground(false)
        super.onStop()
    }
}

@Composable
fun KittySshApp(
    database: AppDatabase,
    initialSharedText: String? = null,
    initialFocusTabId: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sessionManager = remember { SessionManager(scope, database, context.applicationContext) }

    DisposableEffect(sessionManager) {
        AgentNotificationActionReceiver.registerSessionManager(sessionManager)
        onDispose {
            AgentNotificationActionReceiver.registerSessionManager(null)
        }
    }

    var currentDestination by remember { mutableStateOf(NavDestination.SAVED_SESSIONS) }
    var keysPreviousDestination by remember { mutableStateOf(NavDestination.SAVED_SESSIONS) }
    var editingFilePath by remember { mutableStateOf<String?>(null) }
    var keyManagerStartWithGenerate by remember { mutableStateOf(false) }
    var keyManagerStartWithImport by remember { mutableStateOf(false) }
    var keyManagerInitialTab by remember { mutableStateOf(0) }
    var pendingSharedPrompt by remember { mutableStateOf(initialSharedText) }

    val tabs by sessionManager.tabs.collectAsState()
    val activeTabId by sessionManager.activeTabId.collectAsState()
    val pendingHostKeyPrompt by sessionManager.pendingHostKeyPrompt.collectAsState()
    val notifPermPromptTrigger by sessionManager.notificationPermissionPromptTrigger.collectAsState()
    val activeTab = sessionManager.getActiveTab()

    LaunchedEffect(initialFocusTabId, tabs) {
        if (!initialFocusTabId.isNullOrBlank() && tabs.any { it.id == initialFocusTabId }) {
            sessionManager.selectTab(initialFocusTabId)
            currentDestination = NavDestination.TERMINAL
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        TerminalNotificationManager.ensureNotificationChannels(context)
    }

    // Request POST_NOTIFICATIONS runtime permission on Android 13+ when the user first initiates a session
    LaunchedEffect(notifPermPromptTrigger) {
        if (notifPermPromptTrigger > 0L &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            TerminalNotificationManager.shouldRequestNotificationPermissionOnSessionInit(context)
        ) {
            TerminalNotificationManager.markNotificationPermissionRequestedOnSessionInit(context)
            runCatching {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Handle Android system back gesture: returns towards connection screen
    BackHandler(enabled = editingFilePath != null || currentDestination != NavDestination.SAVED_SESSIONS) {
        if (editingFilePath != null) {
            editingFilePath = null
        } else if (currentDestination == NavDestination.TERMINAL) {
            currentDestination = NavDestination.SAVED_SESSIONS
        } else if (currentDestination == NavDestination.APP_MENU) {
            currentDestination = if (tabs.isNotEmpty()) NavDestination.TERMINAL else NavDestination.SAVED_SESSIONS
        } else if (currentDestination == NavDestination.KEYS || currentDestination == NavDestination.SERVERS) {
            keyManagerStartWithGenerate = false
            keyManagerStartWithImport = false
            currentDestination = keysPreviousDestination
        } else if (currentDestination == NavDestination.AGENTS) {
            currentDestination = NavDestination.ORCHESTRATOR
        } else if (currentDestination in listOf(
                NavDestination.SFTP,
                NavDestination.SETTINGS,
                NavDestination.MACROS,
                NavDestination.ORCHESTRATOR
            )
        ) {
            currentDestination = if (tabs.isNotEmpty()) NavDestination.TERMINAL else NavDestination.SAVED_SESSIONS
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (editingFilePath != null) {
                // Fed Remote Code Editor Screen
                FedCodeEditorScreen(
                    filePath = editingFilePath!!,
                    sessionManager = sessionManager,
                    onNavigateBack = { editingFilePath = null }
                )
            } else {
                when (currentDestination) {
                    NavDestination.TERMINAL -> {
                        // Full terminal screen with customisable keybar and no bottom bar
                        TerminalScreen(
                            database = database,
                            sessionManager = sessionManager,
                            onOpenMenu = { currentDestination = NavDestination.APP_MENU },
                            onOpenSettings = { currentDestination = NavDestination.SETTINGS },
                            onOpenSftp = { currentDestination = NavDestination.SFTP },
                            onOpenEditor = {
                                editingFilePath = "/root/server.py"
                            },
                            onOpenEditorWithPath = { targetPath ->
                                editingFilePath = targetPath
                            },
                            onOpenAgents = { currentDestination = NavDestination.AGENTS },
                            onNavigateToSavedSessions = { currentDestination = NavDestination.SAVED_SESSIONS },
                            initialSharedPrompt = pendingSharedPrompt,
                            onConsumeSharedPrompt = { pendingSharedPrompt = null }
                        )
                    }

                    NavDestination.AGENTS -> {
                        AgentsScreen(
                            sessionManager = sessionManager,
                            onOpenMenu = { currentDestination = NavDestination.APP_MENU },
                            onNavigateToTerminalTab = { tabId ->
                                if (tabId.isNotBlank()) {
                                    sessionManager.selectTab(tabId)
                                }
                                currentDestination = if (tabs.isNotEmpty()) NavDestination.TERMINAL else NavDestination.SAVED_SESSIONS
                            },
                            onNavigateToOrchestrator = {
                                currentDestination = NavDestination.ORCHESTRATOR
                            }
                        )
                    }

                    NavDestination.ORCHESTRATOR -> {
                        OrchestratorScreen(
                            sessionManager = sessionManager,
                            onOpenMenu = { currentDestination = NavDestination.APP_MENU },
                            onNavigateToTerminalTab = { tabId ->
                                if (tabId.isNotBlank()) {
                                    sessionManager.selectTab(tabId)
                                }
                                currentDestination = if (tabs.isNotEmpty()) NavDestination.TERMINAL else NavDestination.SAVED_SESSIONS
                            },
                            onNavigateToAgents = {
                                currentDestination = NavDestination.AGENTS
                            }
                        )
                    }

                    NavDestination.APP_MENU -> {
                        // Dedicated Menu / Hub page accessible via top inline tab button or hold & swipe left
                        AppMenuScreen(
                            sessionManager = sessionManager,
                            database = database,
                            onReturnToTerminal = {
                                currentDestination = if (tabs.isNotEmpty()) NavDestination.TERMINAL else NavDestination.SAVED_SESSIONS
                            },
                            onNavigateToSftp = { currentDestination = NavDestination.SFTP },
                            onNavigateToSavedSessions = { currentDestination = NavDestination.SAVED_SESSIONS },
                            onNavigateToServers = {
                                keysPreviousDestination = NavDestination.APP_MENU
                                keyManagerStartWithGenerate = false
                                keyManagerStartWithImport = false
                                keyManagerInitialTab = 1
                                currentDestination = NavDestination.KEYS
                            },
                            onNavigateToKeys = {
                                keysPreviousDestination = NavDestination.APP_MENU
                                keyManagerStartWithGenerate = false
                                keyManagerStartWithImport = false
                                keyManagerInitialTab = 0
                                currentDestination = NavDestination.KEYS
                            },
                            onCreateClientKey = {
                                keysPreviousDestination = NavDestination.APP_MENU
                                keyManagerStartWithGenerate = true
                                keyManagerStartWithImport = false
                                keyManagerInitialTab = 0
                                currentDestination = NavDestination.KEYS
                            },
                            onImportClientKey = {
                                keysPreviousDestination = NavDestination.APP_MENU
                                keyManagerStartWithGenerate = false
                                keyManagerStartWithImport = true
                                keyManagerInitialTab = 0
                                currentDestination = NavDestination.KEYS
                            },
                            onNavigateToMacros = { currentDestination = NavDestination.MACROS },
                            onNavigateToSettings = { currentDestination = NavDestination.SETTINGS },
                            onNavigateToEditor = {
                                editingFilePath = "/root/server.py"
                            },
                            onNavigateToAgents = { currentDestination = NavDestination.AGENTS },
                            onNavigateToOrchestrator = { currentDestination = NavDestination.ORCHESTRATOR }
                        )
                    }

                    NavDestination.SFTP -> {
                        SftpExplorerScreen(
                            sessionManager = sessionManager,
                            onNavigateBack = { currentDestination = NavDestination.APP_MENU },
                            onOpenFileInEditor = { filePath ->
                                editingFilePath = filePath
                            }
                        )
                    }

                    NavDestination.SAVED_SESSIONS -> {
                        SavedSessionsScreen(
                            database = database,
                            sessionManager = sessionManager,
                            onSessionConnected = { currentDestination = NavDestination.TERMINAL },
                            onOpenSftp = { currentDestination = NavDestination.SFTP },
                            onOpenKnownHosts = {
                                keysPreviousDestination = NavDestination.SAVED_SESSIONS
                                keyManagerStartWithGenerate = false
                                keyManagerStartWithImport = false
                                keyManagerInitialTab = 1
                                currentDestination = NavDestination.KEYS
                            },
                            onOpenMenu = { currentDestination = NavDestination.APP_MENU },
                            onOpenKeys = {
                                keysPreviousDestination = NavDestination.SAVED_SESSIONS
                                keyManagerStartWithGenerate = false
                                keyManagerStartWithImport = false
                                keyManagerInitialTab = 0
                                currentDestination = NavDestination.KEYS
                            }
                        )
                    }

                    NavDestination.SERVERS, NavDestination.KEYS -> {
                        KeyManagementScreen(
                            database = database,
                            sessionManager = sessionManager,
                            onHostConnected = { currentDestination = NavDestination.TERMINAL },
                            onNavigateBack = {
                                keyManagerStartWithGenerate = false
                                keyManagerStartWithImport = false
                                currentDestination = keysPreviousDestination
                            },
                            startWithGenerate = keyManagerStartWithGenerate,
                            startWithImport = keyManagerStartWithImport,
                            initialTab = if (currentDestination == NavDestination.SERVERS) 1 else keyManagerInitialTab
                        )
                    }

                    NavDestination.MACROS -> {
                        com.example.ui.macros.MacroManagerScreen(
                            database = database,
                            sessionManager = sessionManager,
                            onNavigateBack = { currentDestination = NavDestination.APP_MENU }
                        )
                    }

                    NavDestination.SETTINGS -> {
                        SettingsScreen(
                            currentTheme = activeTab?.theme ?: RainglowThemes.Aztec,
                            onThemeChanged = { newTheme ->
                                activeTab?.let { sessionManager.setTabTheme(it.id, newTheme) }
                            }
                        )
                    }
                }
            }
        }
    }

    // Global SSH Host Key Fingerprint Verification Dialog (MITM Protection)
    pendingHostKeyPrompt?.let { promptDetails ->
        com.example.ui.connections.HostKeyVerificationDialog(
            details = promptDetails,
            onDismiss = { sessionManager.dismissHostKeyPrompt() }
        )
    }
}

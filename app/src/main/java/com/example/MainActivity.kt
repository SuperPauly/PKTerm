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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardCommandKey
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.AppDatabase
import com.example.data.security.BiometricKeyGate
import com.example.data.shortcuts.InAppActionId
import com.example.data.shortcuts.ShortcutEntry
import com.example.data.shortcuts.ShortcutPayloadType
import com.example.data.shortcuts.ShortcutsYamlManager
import com.example.data.shortcuts.TouchGestureTrigger
import com.example.data.ssh.SessionManager
import com.example.data.storage.PreferencesStore
import com.example.feature.settings.SettingsShell
import com.example.feature.voice.VoiceShell
import com.example.theme.RainglowThemes
import com.example.ui.agents.AgentsScreen
import com.example.ui.editor.FedCodeEditorScreen
import com.example.ui.keys.KeyManagementScreen
import com.example.ui.menu.AppMenuScreen
import com.example.ui.orchestrator.OrchestratorScreen
import com.example.ui.palette.GlobalCommandPaletteOverlay
import com.example.ui.sessions.SavedSessionsScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.sftp.SftpExplorerScreen
import com.example.ui.terminal.AgentNotificationActionReceiver
import com.example.ui.terminal.TerminalCommandMenuOverlay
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
            val typographyConfig by TerminalFontManager.configFlow.collectAsState()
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
        TerminalNotificationManager.setAppInForeground(true)
    }

    override fun onStop() {
        TerminalNotificationManager.setAppInForeground(false)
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

@Composable
fun VtNeoApp(
    database: AppDatabase,
    initialSharedText: String? = null,
    initialFocusTabId: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sessionManager = remember { SessionManager(scope, database, context.applicationContext) }
    val settingsStore = remember { PreferencesStore.create(context, scope) }
    val voiceShell = remember { VoiceShell(context, scope, settingsStore) }
    val settingsShell = remember { SettingsShell(context, scope, settingsStore) }

    DisposableEffect(sessionManager) {
        AgentNotificationActionReceiver.registerSessionManager(sessionManager)
        onDispose {
            AgentNotificationActionReceiver.registerSessionManager(null)
        }
    }

    DisposableEffect(voiceShell) {
        onDispose { voiceShell.close() }
    }
    DisposableEffect(settingsShell) {
        onDispose { settingsShell.close() }
    }

    var currentDestination by remember { mutableStateOf(NavDestination.SAVED_SESSIONS) }
    var keysPreviousDestination by remember { mutableStateOf(NavDestination.SAVED_SESSIONS) }
    var editingFilePath by remember { mutableStateOf<String?>(null) }
    var keyManagerStartWithGenerate by remember { mutableStateOf(false) }
    var keyManagerStartWithImport by remember { mutableStateOf(false) }
    var keyManagerInitialTab by remember { mutableStateOf(0) }
    var pendingSharedPrompt by remember { mutableStateOf(initialSharedText) }
    var showGlobalCommandPalette by remember { mutableStateOf(false) }
    var showGlobalVoiceComposer by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            ShortcutsYamlManager.init(context)
        }
    }

    val tabs by sessionManager.tabs.collectAsState()
    val activeTabId by sessionManager.activeTabId.collectAsState()
    val pendingHostKeyPrompt by sessionManager.pendingHostKeyPrompt.collectAsState()
    val notifPermPromptTrigger by sessionManager.notificationPermissionPromptTrigger.collectAsState()
    val paletteTriggerConfig by ShortcutsYamlManager.triggerConfigFlow.collectAsState()
    val yamlShortcuts by ShortcutsYamlManager.shortcutsFlow.collectAsState()
    val activeTab = sessionManager.getActiveTab()

    val isTerminalCurrentlyOpen = remember(currentDestination, editingFilePath, tabs) {
        editingFilePath == null && currentDestination == NavDestination.TERMINAL && tabs.isNotEmpty()
    }

    fun executeGlobalShortcutEntry(entry: ShortcutEntry) {
        when (entry.type) {
            ShortcutPayloadType.ACTION -> {
                when (InAppActionId.fromId(entry.output)) {
                    InAppActionId.NEW_TERMINAL -> {
                        val newTab = sessionManager.connectLocalEmbeddedLinux()
                        sessionManager.selectTab(newTab.id)
                        editingFilePath = null
                        currentDestination = NavDestination.TERMINAL
                    }
                    InAppActionId.OPEN_SETTINGS -> {
                        editingFilePath = null
                        currentDestination = NavDestination.SETTINGS
                    }
                    InAppActionId.OPEN_EDITOR -> {
                        editingFilePath = "/root/server.py"
                    }
                    InAppActionId.OPEN_SHORTCUTS -> {
                        editingFilePath = null
                        currentDestination = NavDestination.MACROS
                    }
                    InAppActionId.OPEN_SFTP -> {
                        editingFilePath = null
                        currentDestination = NavDestination.SFTP
                    }
                    InAppActionId.OPEN_SAVED_SESSIONS -> {
                        editingFilePath = null
                        currentDestination = NavDestination.SAVED_SESSIONS
                    }
                    InAppActionId.OPEN_KEYS -> {
                        editingFilePath = null
                        keysPreviousDestination = currentDestination
                        keyManagerStartWithGenerate = false
                        keyManagerStartWithImport = false
                        keyManagerInitialTab = 0
                        currentDestination = NavDestination.KEYS
                    }
                    InAppActionId.OPEN_ORCHESTRATOR -> {
                        editingFilePath = null
                        currentDestination = NavDestination.ORCHESTRATOR
                    }
                    InAppActionId.OPEN_AGENTS -> {
                        editingFilePath = null
                        currentDestination = NavDestination.AGENTS
                    }
                    InAppActionId.OPEN_APP_MENU -> {
                        editingFilePath = null
                        currentDestination = NavDestination.APP_MENU
                    }
                    InAppActionId.VOICE_PROMPT_COMPOSER -> {
                        showGlobalVoiceComposer = true
                    }
                    InAppActionId.CLEAR_TERMINAL -> {
                        activeTab?.buffer?.eraseScreen(2)
                        activeTab?.buffer?.cursorRow = 0
                        activeTab?.buffer?.cursorCol = 0
                        activeTab?.buffer?.markAllDirty()
                    }
                    InAppActionId.SPLIT_TERMINAL, InAppActionId.SEARCH_SCROLLBACK, null -> {
                        if (tabs.isEmpty()) {
                            val newTab = sessionManager.createTestingSession("Shell 1")
                            sessionManager.selectTab(newTab.id)
                        }
                        editingFilePath = null
                        currentDestination = NavDestination.TERMINAL
                    }
                }
            }
            ShortcutPayloadType.ANSI -> {
                if (isTerminalCurrentlyOpen) {
                    val bytes = ShortcutsYamlManager.resolveAnsiPayloadBytes(entry.output)
                    sessionManager.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false)
                }
            }
            ShortcutPayloadType.SNIPPET -> {
                if (isTerminalCurrentlyOpen) {
                    val payload = if (entry.autoExecute) "${entry.output}\r" else entry.output
                    sessionManager.sendTextToActiveTab(payload)
                }
            }
        }
    }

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
            }.let {}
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
                .onPreviewKeyEvent { keyEvent ->
                    if (showGlobalCommandPalette || keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val ctrl = keyEvent.isCtrlPressed
                    val alt = keyEvent.isAltPressed
                    val shift = keyEvent.isShiftPressed

                    if (ShortcutsYamlManager.matchesPaletteLaunchTrigger(
                            config = paletteTriggerConfig,
                            key = keyEvent.key,
                            ctrl = ctrl,
                            alt = alt,
                            shift = shift
                        )
                    ) {
                        showGlobalCommandPalette = true
                        return@onPreviewKeyEvent true
                    }

                    val matchedEntry = ShortcutsYamlManager.findMatchingShortcutByKeyChord(
                        key = keyEvent.key,
                        ctrl = ctrl,
                        alt = alt,
                        shift = shift,
                        isTerminalOpen = isTerminalCurrentlyOpen,
                        entries = yamlShortcuts
                    )
                    if (matchedEntry != null) {
                        executeGlobalShortcutEntry(matchedEntry)
                        return@onPreviewKeyEvent true
                    }
                    false
                }
                .pointerInput(paletteTriggerConfig.touchGestureEnabled, paletteTriggerConfig.touchGestureType) {
                    if (!paletteTriggerConfig.touchGestureEnabled) return@pointerInput
                    awaitEachGesture {
                        var startAvgY = 0f
                        var trackedTwoFinger = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val activePointers = event.changes.filter { it.pressed }
                            if (paletteTriggerConfig.touchGestureType == TouchGestureTrigger.THREE_FINGER_TAP &&
                                activePointers.size >= 3
                            ) {
                                showGlobalCommandPalette = true
                                break
                            } else if (paletteTriggerConfig.touchGestureType == TouchGestureTrigger.TWO_FINGER_SWIPE_DOWN &&
                                activePointers.size == 2
                            ) {
                                val avgY = activePointers.map { it.position.y }.average().toFloat()
                                if (!trackedTwoFinger) {
                                    startAvgY = avgY
                                    trackedTwoFinger = true
                                } else if (avgY - startAvgY > 110f) {
                                    showGlobalCommandPalette = true
                                    break
                                }
                            }
                            if (activePointers.isEmpty()) break
                        }
                    }
                }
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
                            voiceShell = voiceShell,
                            onOpenMenu = { currentDestination = NavDestination.APP_MENU },
                            onOpenSettings = { currentDestination = NavDestination.SETTINGS },
                            onOpenShortcutsManager = { currentDestination = NavDestination.MACROS },
                            onOpenCommandPalette = { showGlobalCommandPalette = true },
                            onExecuteGlobalShortcut = { entry -> executeGlobalShortcutEntry(entry) },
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
                            },
                            onOpenSettings = { currentDestination = NavDestination.SETTINGS }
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
                            onNavigateBack = { currentDestination = NavDestination.APP_MENU },
                            onExecuteShortcutEntry = { entry -> executeGlobalShortcutEntry(entry) }
                        )
                    }

                    NavDestination.SETTINGS -> {
                        SettingsScreen(
                            voiceShell = voiceShell,
                            currentTheme = activeTab?.theme ?: RainglowThemes.Aztec,
                            onThemeChanged = { newTheme ->
                                activeTab?.let { sessionManager.setTabTheme(it.id, newTheme) }
                            },
                            onOpenShortcutManager = { currentDestination = NavDestination.MACROS },
                            onOpenCommandPalette = { showGlobalCommandPalette = true },
                            onNavigateBack = {
                                currentDestination = if (tabs.isNotEmpty()) NavDestination.TERMINAL else NavDestination.SAVED_SESSIONS
                            }
                        )
                    }
                }
            }

            // Optional Top-Right Command Palette Trigger Pill on non-terminal screens when Top Bar Button is enabled
            if (paletteTriggerConfig.topBarButtonEnabled &&
                (editingFilePath != null || (currentDestination != NavDestination.TERMINAL && currentDestination != NavDestination.SETTINGS && currentDestination != NavDestination.SAVED_SESSIONS))
            ) {
                Surface(
                    onClick = { showGlobalCommandPalette = true },
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(8.dp),
                    tonalElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 16.dp)
                        .height(30.dp)
                        .testTag("global_topbar_command_palette_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardCommandKey,
                            contentDescription = "Command Palette",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = paletteTriggerConfig.formatKeyboardShortcutBadge(),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            // Optional Floating Command Palette Button across screens when enabled in Settings
            if (paletteTriggerConfig.floatingButtonEnabled) {
                FloatingActionButton(
                    onClick = { showGlobalCommandPalette = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 18.dp, bottom = 78.dp)
                        .size(48.dp)
                        .testTag("global_floating_command_palette_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardCommandKey,
                        contentDescription = "Open Command Palette"
                    )
                }
            }

            // Global Command Palette Overlay (Accessible from anywhere in the app)
            if (showGlobalCommandPalette) {
                GlobalCommandPaletteOverlay(
                    isTerminalOpen = isTerminalCurrentlyOpen,
                    onExecuteEntry = { entry ->
                        showGlobalCommandPalette = false
                        executeGlobalShortcutEntry(entry)
                    },
                    onOpenShortcutManager = {
                        showGlobalCommandPalette = false
                        editingFilePath = null
                        currentDestination = NavDestination.MACROS
                    },
                    onOpenVoiceAndPasteSheet = if (isTerminalCurrentlyOpen) {
                        {
                            showGlobalCommandPalette = false
                            showGlobalVoiceComposer = true
                        }
                    } else {
                        null
                    },
                    onDismiss = { showGlobalCommandPalette = false }
                )
            }
        }
    }

    if (showGlobalVoiceComposer) {
        TerminalCommandMenuOverlay(
            voiceShell = voiceShell,
            shortcutLabel = paletteTriggerConfig.formatKeyboardShortcutBadge(),
            bracketedPasteActive = activeTab?.buffer?.bracketedPasteMode == true,
            initialTab = 0,
            onSendText = { text -> sessionManager.sendTextToActiveTab(text) },
            onSendRawBytes = { bytes -> sessionManager.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false) },
            onDismiss = { showGlobalVoiceComposer = false }
        )
    }

    // Global SSH Host Key Fingerprint Verification Dialog (MITM Protection)
    pendingHostKeyPrompt?.let { promptDetails ->
        com.example.ui.connections.HostKeyVerificationDialog(
            details = promptDetails,
            onDismiss = { sessionManager.dismissHostKeyPrompt() }
        )
    }
}

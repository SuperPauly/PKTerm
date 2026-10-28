package com.example.ui.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import android.content.Intent
import android.net.Uri
import com.example.data.db.AppDatabase
import com.example.data.model.MacroStepType
import com.example.data.model.MacroEntity
import com.example.data.ssh.SessionManager
import com.example.kitty.KittyProtocol
import com.example.kitty.Osc7501State
import com.example.kitty.Osc9ProgressMode
import com.example.kitty.OscSessionSnapshot
import com.example.kitty.ResolvedHyperlink
import com.example.kitty.TerminalBuffer
import com.example.ui.components.CustomizeKeybarSheet
import com.example.ui.components.KeyType
import com.example.ui.components.KeybarDefaults
import com.example.ui.components.KeybarItem
import com.example.ui.components.KittyHardwareCanvas
import com.example.ui.components.QuickKeysBar
import com.example.ui.components.ThemeSelectorSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

sealed interface HoldSwipeDestination {
    data object None : HoldSwipeDestination
    data class SwitchToTab(val tabId: String) : HoldSwipeDestination
    data object OpenMainMenu : HoldSwipeDestination
    data object OpenOptionsSettings : HoldSwipeDestination
}

/**
 * Resolves the target destination for a medium-hold + horizontal swipe gesture:
 * - Left swipe (`dragDeltaX < -thresholdPx`): moves to the open terminal tab on the left if one exists,
 *   otherwise navigates to the Main Menu.
 * - Right swipe (`dragDeltaX > thresholdPx`): moves to the open terminal tab on the right if one exists,
 *   otherwise navigates to the Options / Settings screen.
 */
fun resolveMediumHoldSwipeDestination(
    tabIds: List<String>,
    activeTabId: String,
    dragDeltaX: Float,
    thresholdPx: Float = 36f
): HoldSwipeDestination {
    if (kotlin.math.abs(dragDeltaX) < thresholdPx) return HoldSwipeDestination.None
    val activeIndex = tabIds.indexOf(activeTabId).let { if (it == -1) 0 else it }
    return if (dragDeltaX < 0f) {
        if (tabIds.size > 1 && activeIndex > 0) {
            HoldSwipeDestination.SwitchToTab(tabIds[activeIndex - 1])
        } else {
            HoldSwipeDestination.OpenMainMenu
        }
    } else {
        if (tabIds.size > 1 && activeIndex in 0 until tabIds.lastIndex) {
            HoldSwipeDestination.SwitchToTab(tabIds[activeIndex + 1])
        } else {
            HoldSwipeDestination.OpenOptionsSettings
        }
    }
}

@Composable
fun TerminalScreen(
    database: AppDatabase,
    sessionManager: SessionManager,
    onOpenMenu: () -> Unit,
    onOpenSftp: () -> Unit,
    onOpenEditor: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onNavigateToSavedSessions: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tabs by sessionManager.tabs.collectAsState()
    val activeTabId by sessionManager.activeTabId.collectAsState()
    val activeTab = sessionManager.getActiveTab()

    val allMacros by database.macroDao().getAllMacros().collectAsState(initial = emptyList())

    var isCtrlActive by remember { mutableStateOf(false) }
    var isAltActive by remember { mutableStateOf(false) }

    // If no tabs remain open, navigate to Saved Sessions
    LaunchedEffect(tabs) {
        if (tabs.isEmpty()) {
            onNavigateToSavedSessions()
        }
    }

    // Persistent typography & notification settings
    LaunchedEffect(Unit) {
        TerminalFontManager.init(context)
        TerminalNotificationManager.init(context)
    }
    val typographyConfig by TerminalFontManager.configFlow.collectAsState()
    val notificationConfig by TerminalNotificationManager.configFlow.collectAsState()
    val latestInAppAlert by TerminalNotificationManager.latestInAppAlert.collectAsState()

    // Synchronize OSC 9 policies & remote macro lookup across tabs
    LaunchedEffect(tabs, notificationConfig.osc9PolicyConfig, allMacros) {
        tabs.forEach { tab ->
            tab.buffer.oscState.osc9PolicyConfig = notificationConfig.osc9PolicyConfig
            tab.parser.onRemoteMacroLookup = { macroName ->
                allMacros.find { it.allowRemoteTrigger && it.name.equals(macroName, ignoreCase = true) }?.id
            }
        }
    }

    val activeTypeface = remember(typographyConfig.fontId) {
        TerminalFontManager.getTypeface(context, typographyConfig.fontId)
    }

    var showThemeSheet by remember { mutableStateOf(false) }
    var showFontSelectionSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameInputText by remember { mutableStateOf("") }
    var showCustomizeKeybarSheet by remember { mutableStateOf(false) }
    var showTranscriptSheet by remember { mutableStateOf(false) }
    var showCommandMenuOverlay by remember { mutableStateOf(false) }
    var commandMenuInitialTab by remember { mutableIntStateOf(0) }
    var pendingHyperlinkConfirmation by remember { mutableStateOf<ResolvedHyperlink?>(null) }

    val fallbackOscFlow = remember { MutableStateFlow(OscSessionSnapshot()) }
    val oscSnapshot by (activeTab?.buffer?.oscState?.snapshot ?: fallbackOscFlow).collectAsState()

    val shortcutLabel = remember(notificationConfig.commandMenuShortcutKey, notificationConfig.commandMenuRequiresCtrl) {
        val keyChar = notificationConfig.commandMenuShortcutKey.uppercase().ifEmpty { "P" }
        if (notificationConfig.commandMenuRequiresCtrl) "Ctrl+$keyChar" else keyChar
    }

    // Persistent customisable keybar keys
    var customKeys by remember { mutableStateOf(KeybarDefaults.loadSavedKeyOrder(context)) }

    // Automatically synchronize pinned macros to keybar
    LaunchedEffect(allMacros) {
        val pinned = allMacros.filter { it.addedToKeybar }
        val currentMacroIds = customKeys.filter { it.type == KeyType.MACRO }.mapNotNull { it.macroId }.toSet()
        val missing = pinned.filter { it.id !in currentMacroIds }
        if (missing.isNotEmpty()) {
            val updated = customKeys.toMutableList()
            for (m in missing) {
                updated.add(
                    KeybarItem(
                        id = "macro_${m.id}",
                        label = m.shortcutLabel,
                        type = KeyType.MACRO,
                        macroId = m.id,
                        colorHex = m.colorHex
                    )
                )
            }
            customKeys = updated
            KeybarDefaults.saveKeyOrder(context, updated)
        }
    }

    fun executeMacro(macroId: String) {
        scope.launch {
            val macro = database.macroDao().getMacroById(macroId) ?: allMacros.find { it.id == macroId }
            if (macro != null) {
                val steps = macro.parseSteps()
                for (step in steps) {
                    when (step.type) {
                        MacroStepType.SEND_TEXT -> sessionManager.sendTextToActiveTab(step.payload)
                        MacroStepType.PRESS_KEY -> sessionManager.sendKeyToActiveTab(step.keyCode)
                        MacroStepType.CTRL_COMBO -> {
                            val key = step.payload.firstOrNull() ?: 'c'
                            val ctrlCode = if (key in 'a'..'z') key.code - 96 else if (key in 'A'..'Z') key.code - 64 else key.code
                            sessionManager.sendBytesToActiveTab(byteArrayOf(ctrlCode.toByte()))
                        }
                        MacroStepType.DELAY -> delay(step.delayMs)
                    }
                }
            }
        }
    }

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var imeFieldValue by remember {
        mutableStateOf(TextFieldValue(TERMINAL_IME_SENTINEL, TextRange(TERMINAL_IME_SENTINEL.length)))
    }

    // Guard focusRequester so it only runs when BasicTextField is attached in composition
    LaunchedEffect(activeTabId, activeTab != null) {
        if (activeTab != null) {
            activeTab.buffer.oscState.markTasks7501Seen()
            androidx.compose.runtime.withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Compose TabbedSessionManager enabling seamless multi-tab SSH connections
        TabbedSessionManager(
            sessionManager = sessionManager,
            database = database,
            onOpenMenu = onOpenMenu,
            onNavigateToSavedSessions = onNavigateToSavedSessions
        )

        // Terminal Action Bar (Font buttons removed; controlled via pinch-to-zoom and Settings)
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth().height(38.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Active Theme Pill
                activeTab?.let { tab ->
                    Surface(
                        onClick = { showThemeSheet = true },
                        color = tab.theme.background,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(26.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = "Rainglow Theme",
                                tint = tab.theme.foreground,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = tab.theme.name,
                                color = tab.theme.foreground,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Compact Live OSC Program Status / Context / Prompt Exit Pill
                val primaryTask = oscSnapshot.primaryTask7501
                val status21337 = oscSnapshot.status21337
                val currentCtx = oscSnapshot.currentContext3008
                val lastExit = oscSnapshot.prompt133.lastExitCode
                val badge1337 = oscSnapshot.resolvedBadge1337

                val hasCompactOscPill = primaryTask != null ||
                    status21337.isActive ||
                    currentCtx != null ||
                    lastExit != null ||
                    !badge1337.isNullOrBlank()

                if (hasCompactOscPill) {
                    Spacer(modifier = Modifier.width(6.dp))
                    val pillColor = when {
                        primaryTask?.state == Osc7501State.BLOCKED -> Color(0xFFF59E0B)
                        primaryTask?.state == Osc7501State.ERROR || (lastExit != null && lastExit != 0) -> Color(0xFFEF4444)
                        primaryTask?.state == Osc7501State.WORKING -> Color(0xFF38BDF8)
                        primaryTask?.state == Osc7501State.DONE -> Color(0xFF10B981)
                        status21337.indicatorColorHex != null -> parseHexColorOrDefault(status21337.indicatorColorHex, Color(0xFFA855F7))
                        else -> Color(0xFF38BDF8)
                    }
                    val pillText = buildString {
                        when {
                            primaryTask != null -> {
                                append(primaryTask.app ?: primaryTask.id)
                                append(": ")
                                append(primaryTask.title ?: primaryTask.state.wireName)
                                primaryTask.progress?.let { append(" ($it%)") }
                            }
                            status21337.isActive -> {
                                append(status21337.status ?: status21337.detail ?: "Status")
                            }
                            currentCtx != null -> {
                                append("[${currentCtx.type}] ")
                                append(listOfNotNull(currentCtx.user, currentCtx.hostname).joinToString("@").ifEmpty { currentCtx.cwd ?: currentCtx.id })
                            }
                            !badge1337.isNullOrBlank() -> {
                                append(badge1337)
                            }
                        }
                        if (lastExit != null) {
                            if (isNotEmpty()) append(" • ")
                            append(if (lastExit == 0) "✓0" else "✗$lastExit")
                        }
                    }

                    Surface(
                        onClick = {
                            commandMenuInitialTab = 3
                            showCommandMenuOverlay = true
                        },
                        color = pillColor.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, pillColor.copy(alpha = 0.65f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .height(26.dp)
                            .testTag("osc_header_status_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(pillColor, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = pillText.take(38),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (oscSnapshot.sbqueryEnabled) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        color = Color(0xFF6366F1).copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, Color(0xFF6366F1).copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(26.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(Color(0xFF6366F1), CircleShape)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "SBQUERY",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF818CF8)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // Command Menu Overlay Shortcut Button (Ctrl+P by default)
                Surface(
                    onClick = {
                        commandMenuInitialTab = 0
                        showCommandMenuOverlay = true
                    },
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("open_command_menu_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = "Command Menu Overlay",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = shortcutLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Clear screen button
                IconButton(
                    onClick = {
                        activeTab?.buffer?.eraseScreen(2)
                        activeTab?.buffer?.cursorRow = 0
                        activeTab?.buffer?.cursorCol = 0
                        activeTab?.buffer?.markAllDirty()
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = "Clear Terminal",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                }

                // Session Transcript & Logging button
                IconButton(
                    onClick = { showTranscriptSheet = true },
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = "Session Transcript & Logging",
                            tint = if (activeTab?.isLoggingEnabled == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                        if (activeTab?.isLoggingEnabled == true) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(Color(0xFFE53935), CircleShape)
                            )
                        }
                    }
                }

                // Toggle Soft Keyboard button
                IconButton(
                    onClick = {
                        runCatching { focusRequester.requestFocus() }
                        keyboardController?.show()
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Keyboard,
                        contentDescription = "Open Keyboard",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // OSC 9;4 Progress Indicator Bar
        if (oscSnapshot.progress9.mode != Osc9ProgressMode.HIDDEN) {
            val progressColor = when (oscSnapshot.progress9.mode) {
                Osc9ProgressMode.ERROR -> Color(0xFFEF4444)
                Osc9ProgressMode.PAUSED -> Color(0xFFF59E0B)
                else -> Color(0xFF38BDF8)
            }
            if (oscSnapshot.progress9.mode == Osc9ProgressMode.INDETERMINATE) {
                LinearProgressIndicator(
                    color = progressColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .testTag("osc9_progress_bar")
                )
            } else {
                LinearProgressIndicator(
                    progress = { (oscSnapshot.progress9.progress / 100f).coerceIn(0f, 1f) },
                    color = progressColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .testTag("osc9_progress_bar")
                )
            }
        }

        // Security Confirmation Prompt for Remote Clipboard Read (OSC 52 ; c ; ?)
        oscSnapshot.pendingOsc52Read?.let { readReq ->
            if (notificationConfig.osc52ReadPromptEnabled) {
                Surface(
                    color = Color(0xFF1E1B4B),
                    border = BorderStroke(1.dp, Color(0xFFA855F7)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("osc52_read_prompt_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Clipboard Read Request (OSC 52)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = Color.White
                            )
                            Text(
                                text = "Remote program requested to read your Android clipboard (${readReq.selectionTarget}).",
                                fontSize = 11.sp,
                                color = Color(0xFFDDD6FE)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = { sessionManager.denyOsc52ClipboardRead() },
                                modifier = Modifier.testTag("osc52_deny_button")
                            ) {
                                Text("Deny", fontSize = 11.sp, color = Color(0xFFF87171))
                            }
                            Button(
                                onClick = { sessionManager.approveOsc52ClipboardRead() },
                                modifier = Modifier.testTag("osc52_allow_button")
                            ) {
                                Text("Allow", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // Terminal Resume Protocol (OSC 88) Confirmation Banner
        val resumeSpec = oscSnapshot.resumeSpec88
        if (resumeSpec != null && !resumeSpec.userDismissedPrompt && !resumeSpec.isExpired() && notificationConfig.osc88ResumePromptEnabled) {
            Surface(
                color = Color(0xFF064E3B),
                border = BorderStroke(1.dp, Color(0xFF10B981)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("osc88_resume_prompt_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Session Resume Armed (OSC 88): ${resumeSpec.label ?: resumeSpec.id}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = Color.White
                        )
                        Text(
                            text = resumeSpec.command,
                            fontSize = 11.sp,
                            color = Color(0xFFA7F3D0)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { sessionManager.dismissOsc88ResumePrompt() },
                            modifier = Modifier.testTag("osc88_dismiss_button")
                        ) {
                            Text("Later", fontSize = 11.sp, color = Color(0xFFA7F3D0))
                        }
                        Button(
                            onClick = { sessionManager.executeOsc88Resume() },
                            modifier = Modifier.testTag("osc88_run_button")
                        ) {
                            Text("Resume", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // ConEmu OSC 9;1 Sleep Indicator Banner (when honored by policy)
        val sleep9 = oscSnapshot.sleep9
        if (sleep9 != null && sleep9.durationMs > 0) {
            Surface(
                color = Color(0xFF1E293B),
                border = BorderStroke(1.dp, Color(0xFF38BDF8)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("osc9_sleep_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Paused (${sleep9.durationMs} ms) — OSC 9;1",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFBAE6FD)
                    )
                    TextButton(
                        onClick = { activeTab?.buffer?.oscState?.clearSleep9() },
                        modifier = Modifier.testTag("osc9_sleep_skip_button")
                    ) {
                        Text("Skip", fontSize = 11.sp, color = Color(0xFF38BDF8))
                    }
                }
            }
        }

        // ConEmu OSC 9;5 Wait for Key Non-Blocking Banner
        val waitKey9 = oscSnapshot.waitKey9
        if (waitKey9.active) {
            Surface(
                color = Color(0xFF451A03),
                border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("osc9_wait_key_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Waiting for Key (OSC 9;5)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = Color.White
                        )
                        Text(
                            text = waitKey9.message,
                            fontSize = 11.sp,
                            color = Color(0xFFFDE68A)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { activeTab?.buffer?.oscState?.clearWaitKey9() },
                            modifier = Modifier.testTag("osc9_wait_key_dismiss_button")
                        ) {
                            Text("Dismiss", fontSize = 11.sp, color = Color(0xFFFDE68A))
                        }
                        Button(
                            onClick = {
                                activeTab?.buffer?.oscState?.clearWaitKey9()
                                sessionManager.sendKeyToActiveTab(KittyProtocol.KEY_ENTER)
                            },
                            modifier = Modifier.testTag("osc9_wait_key_continue_button")
                        ) {
                            Text("Continue", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // ConEmu OSC 9;6 Remote Macro Confirmation Banner
        oscSnapshot.pendingMacro9_6?.let { macroReq ->
            Surface(
                color = Color(0xFF1E1B4B),
                border = BorderStroke(1.dp, Color(0xFF38BDF8)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("osc9_macro_prompt_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Remote Macro Request (OSC 9;6)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = Color.White
                        )
                        Text(
                            text = "Run saved macro \"${macroReq.macroName}\"?",
                            fontSize = 11.sp,
                            color = Color(0xFFBAE6FD)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { activeTab?.buffer?.oscState?.consumeMacro9_6() },
                            modifier = Modifier.testTag("osc9_macro_deny_button")
                        ) {
                            Text("Ignore", fontSize = 11.sp, color = Color(0xFFF87171))
                        }
                        Button(
                            onClick = {
                                val req = activeTab?.buffer?.oscState?.consumeMacro9_6()
                                val targetMacroId = req?.macroId
                                    ?: allMacros.find { it.allowRemoteTrigger && it.name.equals(macroReq.macroName, ignoreCase = true) }?.id
                                if (targetMacroId != null) {
                                    executeMacro(targetMacroId)
                                }
                            },
                            modifier = Modifier.testTag("osc9_macro_run_button")
                        ) {
                            Text("Run Macro", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // In-App OSC Notification Popup Banner (OSC 9, 99, 777, 52, 7501, 133)
        latestInAppAlert?.let { alert ->
            Surface(
                color = Color(0xFF0F172A),
                border = BorderStroke(1.dp, Color(0xFF38BDF8)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("in_app_osc_notification_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = Color(0xFF0284C7),
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = "OSC ${alert.oscCode}",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = alert.title,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = Color.White
                            )
                        }
                        if (alert.message.isNotEmpty()) {
                            Text(
                                text = alert.message,
                                fontSize = 11.sp,
                                color = Color(0xFFBAE6FD)
                            )
                        }
                    }
                    TextButton(onClick = { TerminalNotificationManager.dismissInAppAlert() }) {
                        Text("Dismiss", fontSize = 11.sp, color = Color(0xFF38BDF8))
                    }
                }
            }
        }

        // Terminal Rendering Canvas with Medium-Hold & Swipe Left/Right navigation
        var holdDragAccumulatedX by remember { mutableFloatStateOf(0f) }
        var holdSwipeHandled by remember { mutableStateOf(false) }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(tabs, activeTabId) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            holdDragAccumulatedX = 0f
                            holdSwipeHandled = false
                        },
                        onDragEnd = {
                            holdDragAccumulatedX = 0f
                            holdSwipeHandled = false
                        },
                        onDragCancel = {
                            holdDragAccumulatedX = 0f
                            holdSwipeHandled = false
                        },
                        onDrag = { change, dragAmount ->
                            if (holdSwipeHandled) return@detectDragGesturesAfterLongPress
                            holdDragAccumulatedX += dragAmount.x
                            val destination = resolveMediumHoldSwipeDestination(
                                tabIds = tabs.map { it.id },
                                activeTabId = activeTabId,
                                dragDeltaX = holdDragAccumulatedX,
                                thresholdPx = 36f
                            )
                            if (destination != HoldSwipeDestination.None) {
                                holdSwipeHandled = true
                                change.consume()
                                when (destination) {
                                    is HoldSwipeDestination.SwitchToTab -> sessionManager.selectTab(destination.tabId)
                                    HoldSwipeDestination.OpenMainMenu -> onOpenMenu()
                                    HoldSwipeDestination.OpenOptionsSettings -> onOpenSettings()
                                    HoldSwipeDestination.None -> {}
                                }
                            }
                        }
                    )
                }
        ) {
            if (activeTab != null) {
                val sendEnterAction: () -> Unit = {
                    sessionManager.sendKeyToActiveTab(
                        unicodeKey = KittyProtocol.KEY_ENTER,
                        alt = isAltActive,
                        ctrl = isCtrlActive
                    )
                    if (isCtrlActive) isCtrlActive = false
                    if (isAltActive) isAltActive = false
                    imeFieldValue = TextFieldValue(TERMINAL_IME_SENTINEL, TextRange(TERMINAL_IME_SENTINEL.length))
                }

                // Single-line sentinel input bridge for Android soft and hardware keyboards
                BasicTextField(
                    value = imeFieldValue,
                    onValueChange = { newValue ->
                        val shortcutChar = notificationConfig.commandMenuShortcutKey.uppercase().firstOrNull() ?: 'P'
                        val rawDiff = if (newValue.text.startsWith(TERMINAL_IME_SENTINEL)) {
                            newValue.text.substring(TERMINAL_IME_SENTINEL.length)
                        } else {
                            newValue.text.replace(TERMINAL_IME_SENTINEL, "")
                        }
                        val matchesShortcut = rawDiff.length == 1 &&
                            rawDiff[0].uppercaseChar() == shortcutChar &&
                            (!notificationConfig.commandMenuRequiresCtrl || isCtrlActive)

                        if (matchesShortcut) {
                            isCtrlActive = false
                            isAltActive = false
                            showCommandMenuOverlay = true
                        } else {
                            processTerminalImeInput(
                                newText = newValue.text,
                                isCtrlActive = isCtrlActive,
                                isAltActive = isAltActive,
                                onClearModifiers = {
                                    isCtrlActive = false
                                    isAltActive = false
                                },
                                sessionManager = sessionManager
                            )
                        }
                        imeFieldValue = TextFieldValue(
                            text = TERMINAL_IME_SENTINEL,
                            selection = TextRange(TERMINAL_IME_SENTINEL.length),
                            composition = null
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Send,
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false
                    ),
                    keyboardActions = KeyboardActions(
                        onSend = { sendEnterAction() },
                        onDone = { sendEnterAction() },
                        onGo = { sendEnterAction() },
                        onNext = { sendEnterAction() },
                        onPrevious = { sendEnterAction() },
                        onSearch = { sendEnterAction() }
                    ),
                    cursorBrush = SolidColor(Color.Transparent),
                    modifier = Modifier
                        .size(1.dp)
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val ctrl = isCtrlActive || keyEvent.isCtrlPressed
                            val alt = isAltActive || keyEvent.isAltPressed
                            val shift = keyEvent.isShiftPressed

                            // Check configurable Command Menu Overlay shortcut (default Ctrl+P)
                            val shortcutChar = notificationConfig.commandMenuShortcutKey.uppercase().firstOrNull() ?: 'P'
                            val expectedKey = when (shortcutChar) {
                                'P' -> Key.P
                                'K' -> Key.K
                                'O' -> Key.O
                                'B' -> Key.B
                                ' ' -> Key.Spacebar
                                else -> Key.P
                            }
                            if (keyEvent.key == expectedKey && (!notificationConfig.commandMenuRequiresCtrl || ctrl)) {
                                if (isCtrlActive) isCtrlActive = false
                                if (isAltActive) isAltActive = false
                                showCommandMenuOverlay = true
                                return@onPreviewKeyEvent true
                            }

                            val mappedKittyKey: Int? = when (keyEvent.key) {
                                Key.Enter, Key.NumPadEnter -> KittyProtocol.KEY_ENTER
                                Key.Backspace -> KittyProtocol.KEY_BACKSPACE
                                Key.Delete -> KittyProtocol.KEY_DELETE
                                Key.Tab -> KittyProtocol.KEY_TAB
                                Key.Escape -> KittyProtocol.KEY_ESCAPE
                                Key.DirectionUp -> KittyProtocol.KEY_UP
                                Key.DirectionDown -> KittyProtocol.KEY_DOWN
                                Key.DirectionLeft -> KittyProtocol.KEY_LEFT
                                Key.DirectionRight -> KittyProtocol.KEY_RIGHT
                                Key.MoveHome -> KittyProtocol.KEY_HOME
                                Key.MoveEnd -> KittyProtocol.KEY_END
                                Key.PageUp -> KittyProtocol.KEY_PAGE_UP
                                Key.PageDown -> KittyProtocol.KEY_PAGE_DOWN
                                Key.Insert -> KittyProtocol.KEY_INSERT
                                else -> null
                            }

                            if (mappedKittyKey != null) {
                                sessionManager.sendKeyToActiveTab(
                                    unicodeKey = mappedKittyKey,
                                    shift = shift,
                                    alt = alt,
                                    ctrl = ctrl
                                )
                                if (isCtrlActive) isCtrlActive = false
                                if (isAltActive) isAltActive = false
                                imeFieldValue = TextFieldValue(
                                    text = TERMINAL_IME_SENTINEL,
                                    selection = TextRange(TERMINAL_IME_SENTINEL.length),
                                    composition = null
                                )
                                true
                            } else {
                                false
                            }
                        }
                )

                // Native Hardware-Accelerated Canvas
                KittyHardwareCanvas(
                    buffer = activeTab.buffer,
                    theme = activeTab.theme,
                    fontSizeSp = typographyConfig.fontSizeSp,
                    typeface = activeTypeface,
                    lineSpacingMultiplier = typographyConfig.lineSpacingMultiplier,
                    invertScrollDirection = typographyConfig.invertScrollDirection,
                    onFontSizeChanged = { TerminalFontManager.updateConfig(context, fontSizeSp = it) },
                    onPtyResize = { cols, rows, widthPx, heightPx ->
                        activeTab.updatePtySize(cols, rows, widthPx, heightPx)
                    },
                    onAlternateScreenScroll = { linesDelta, col, row ->
                        sessionManager.sendAlternateScreenScrollToActiveTab(linesDelta, col, row)
                    },
                    onHyperlinkTapped = { resolvedLink ->
                        pendingHyperlinkConfirmation = resolvedLink
                    },
                    onTap = {
                        runCatching { focusRequester.requestFocus() }
                        keyboardController?.show()
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "No Active SSH Session",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Connect to a remote server or VPS to open an interactive terminal session.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = onNavigateToSavedSessions,
                            modifier = Modifier.testTag("connect_server_empty_state_button")
                        ) {
                            Icon(Icons.Default.Lan, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Open Saved Sessions")
                        }
                    }
                }
            }
        }

        // Customisable Keybar above the touch keyboard with ASCII and function keys
        QuickKeysBar(
            keys = customKeys,
            isCtrlActive = isCtrlActive,
            onToggleCtrl = { isCtrlActive = !isCtrlActive },
            isAltActive = isAltActive,
            onToggleAlt = { isAltActive = !isAltActive },
            onKeySend = { unicodeKey ->
                val shortcutChar = notificationConfig.commandMenuShortcutKey.uppercase().firstOrNull() ?: 'P'
                if (isCtrlActive && unicodeKey.toChar().uppercaseChar() == shortcutChar) {
                    isCtrlActive = false
                    isAltActive = false
                    showCommandMenuOverlay = true
                    return@QuickKeysBar
                }
                sessionManager.sendKeyToActiveTab(
                    unicodeKey = unicodeKey,
                    alt = isAltActive,
                    ctrl = isCtrlActive
                )
                if (isCtrlActive) isCtrlActive = false
                if (isAltActive) isAltActive = false
            },
            onTextSend = { text ->
                sessionManager.sendTextToActiveTab(text)
            },
            onTriggerMacro = { macroId ->
                executeMacro(macroId)
            },
            onOpenCustomize = {
                showCustomizeKeybarSheet = true
            }
        )
    }

    // OSC 8 Hyperlink Target Verification Dialog
    pendingHyperlinkConfirmation?.let { link ->
        AlertDialog(
            onDismissRequest = { pendingHyperlinkConfirmation = null },
            title = { Text("Open Terminal Link (OSC 8)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (link.displayText.isNotBlank() && link.displayText != link.uri) {
                        Text(
                            text = "Visible Text: ${link.displayText}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "Target URL:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = link.uri,
                            fontSize = 12.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targetUri = link.uri
                        pendingHyperlinkConfirmation = null
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUri)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }
                    },
                    modifier = Modifier.testTag("osc8_hyperlink_open_button")
                ) {
                    Text("Open Link")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingHyperlinkConfirmation = null },
                    modifier = Modifier.testTag("osc8_hyperlink_cancel_button")
                ) {
                    Text("Cancel")
                }
            },
            modifier = Modifier.testTag("osc8_hyperlink_confirm_dialog")
        )
    }

    // ConEmu OSC 9;2 In-App Queued Message Box Dialog
    oscSnapshot.messageBoxQueue9.firstOrNull()?.let { msgBox ->
        AlertDialog(
            onDismissRequest = { activeTab?.buffer?.oscState?.dismissNextMessageBox9() },
            title = {
                val queueBadge = if (oscSnapshot.messageBoxQueue9.size > 1) {
                    " (1 of ${oscSnapshot.messageBoxQueue9.size})"
                } else {
                    ""
                }
                Text("Terminal Message (OSC 9;2)$queueBadge")
            },
            text = {
                Text(
                    text = msgBox.text,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { activeTab?.buffer?.oscState?.dismissNextMessageBox9() },
                    modifier = Modifier.testTag("osc9_message_box_ok_button")
                ) {
                    Text("OK")
                }
            },
            dismissButton = if (oscSnapshot.messageBoxQueue9.size > 1) {
                {
                    TextButton(
                        onClick = { activeTab?.buffer?.oscState?.clearMessageBoxes9() },
                        modifier = Modifier.testTag("osc9_message_box_dismiss_all_button")
                    ) {
                        Text("Dismiss All")
                    }
                }
            } else null,
            modifier = Modifier.testTag("osc9_message_box_dialog")
        )
    }

    // Ctrl+P Command Menu Overlay (Paste Mode + Voice Input + Snippets + Tmux Controls + Status & OSC Inspector)
    if (showCommandMenuOverlay) {
        TerminalCommandMenuOverlay(
            shortcutLabel = shortcutLabel,
            bracketedPasteActive = activeTab?.buffer?.bracketedPasteMode == true,
            initialTab = commandMenuInitialTab,
            oscSnapshot = oscSnapshot,
            onJumpToMark = { absRow ->
                activeTab?.buffer?.scrollToAbsoluteRow(absRow)
            },
            onExecuteOsc88Resume = {
                sessionManager.executeOsc88Resume()
            },
            onClearOsc88Resume = {
                sessionManager.clearOsc88Resume()
            },
            onSimulateOscSequence = { seq ->
                activeTab?.parser?.processString(seq)
            },
            onSendText = { text ->
                sessionManager.sendTextToActiveTab(text)
            },
            onSendRawBytes = { bytes ->
                sessionManager.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false)
            },
            onDismiss = { showCommandMenuOverlay = false }
        )
    }

    // Customize Keybar Order Bottom Sheet
    if (showCustomizeKeybarSheet) {
        CustomizeKeybarSheet(
            keys = customKeys,
            availableMacros = allMacros,
            onKeysReordered = { newOrder ->
                customKeys = newOrder
                KeybarDefaults.saveKeyOrder(context, newOrder)
            },
            onResetToDefault = {
                customKeys = KeybarDefaults.defaultKeys
                KeybarDefaults.saveKeyOrder(context, KeybarDefaults.defaultKeys)
            },
            onDismiss = { showCustomizeKeybarSheet = false }
        )
    }

    // Rainglow Theme Selector Modal Sheet
    if (showThemeSheet && activeTab != null) {
        ThemeSelectorSheet(
            currentTheme = activeTab.theme,
            onSelectTheme = { newTheme ->
                sessionManager.setTabTheme(activeTab.id, newTheme)
            },
            onDismiss = { showThemeSheet = false }
        )
    }

    // Rename Tab Dialog
    if (showRenameDialog && activeTab != null) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Tab") },
            text = {
                OutlinedTextField(
                    value = renameInputText,
                    onValueChange = { renameInputText = it },
                    label = { Text("Tab Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (renameInputText.isNotBlank()) {
                            sessionManager.renameTab(activeTab.id, renameInputText.trim())
                        }
                        showRenameDialog = false
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Session Transcript Log Modal Sheet
    if (showTranscriptSheet && activeTab != null) {
        SessionTranscriptSheet(
            tab = activeTab,
            onDismiss = { showTranscriptSheet = false }
        )
    }

    // Terminal Typography & Font Selection Sheet
    if (showFontSelectionSheet) {
        TerminalFontSelectionSheet(
            theme = activeTab?.theme ?: com.example.theme.RainglowThemes.Aztec,
            onDismissRequest = { showFontSelectionSheet = false }
        )
    }
}

internal const val TERMINAL_IME_SENTINEL = "\u200B"

/**
 * Processes text diffs from the Android soft keyboard IME bridge and feeds them into the
 * Flow-based `stdin` input pipeline ([TerminalStdinFlow]):
 * - Bypasses Android `EditorInfo` IME composition lag by immediately resetting the sentinel buffer.
 * - Detects Backspace when the sentinel character (\u200B) is deleted.
 * - Translates all soft-keyboard Enter/newline events (\n or \r) into immediate Carriage Return (\r).
 */
internal fun processTerminalImeInput(
    newText: String,
    isCtrlActive: Boolean,
    isAltActive: Boolean,
    onClearModifiers: () -> Unit,
    sessionManager: SessionManager
) {
    if (newText == TERMINAL_IME_SENTINEL) return

    // If the user pressed Backspace on the soft keyboard, the sentinel was deleted
    if (newText.isEmpty()) {
        sessionManager.sendKeyToActiveTab(
            unicodeKey = KittyProtocol.KEY_BACKSPACE,
            alt = isAltActive,
            ctrl = isCtrlActive
        )
        if (isCtrlActive || isAltActive) onClearModifiers()
        return
    }

    val payload = if (newText.startsWith(TERMINAL_IME_SENTINEL)) {
        newText.substring(TERMINAL_IME_SENTINEL.length)
    } else {
        newText.replace(TERMINAL_IME_SENTINEL, "")
    }

    if (payload.isEmpty()) return

    sessionManager.sendTextToActiveTab(
        text = payload,
        ctrl = isCtrlActive,
        alt = isAltActive
    )
    if (isCtrlActive || isAltActive) {
        onClearModifiers()
    }
}

private fun parseHexColorOrDefault(hex: String?, defaultColor: Color): Color {
    if (hex.isNullOrBlank()) return defaultColor
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Exception) {
        defaultColor
    }
}


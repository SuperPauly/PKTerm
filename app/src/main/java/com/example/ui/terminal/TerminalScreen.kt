package com.example.ui.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.AppDatabase
import com.example.data.model.MacroStepType
import com.example.data.ssh.SessionManager
import com.example.kitty.KittyProtocol
import com.example.kitty.Osc7501State
import com.example.kitty.Osc9ProgressMode
import com.example.kitty.OscSessionSnapshot
import com.example.kitty.ResolvedHyperlink
import com.example.ui.components.CustomizeKeybarSheet
import com.example.ui.components.HardwareKeyMapper
import com.example.ui.components.KeyType
import com.example.ui.components.KeybarDefaults
import com.example.ui.components.KeybarItem
import com.example.ui.components.KittyHardwareCanvas
import com.example.ui.components.LongPressGestureOutcome
import com.example.ui.components.ModifierLatchState
import com.example.ui.components.ModifierStateMachine
import com.example.ui.components.QuickKeysBar
import com.example.ui.components.TerminalCellCoord
import com.example.ui.components.TerminalPasteHelper
import com.example.ui.components.TerminalSelectionController
import com.example.ui.components.TerminalSelectionRange
import com.example.ui.components.ThemeSelectorSheet
import com.example.ui.components.resolveLongPressGestureOutcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

enum class SplitPaneLayout {
    NONE,
    HORIZONTAL,
    VERTICAL
}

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
    onOpenEditorWithPath: (String) -> Unit = { onOpenEditor() },
    onOpenAgents: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenShortcutsManager: () -> Unit = {},
    onOpenCommandPalette: (() -> Unit)? = null,
    onExecuteGlobalShortcut: ((com.example.data.shortcuts.ShortcutEntry) -> Unit)? = null,
    onNavigateToSavedSessions: () -> Unit = {},
    initialSharedPrompt: String? = null,
    onConsumeSharedPrompt: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val tabs by sessionManager.tabs.collectAsState()
    val activeTabId by sessionManager.activeTabId.collectAsState()
    val activeTab = sessionManager.getActiveTab()

    val allMacros by database.macroDao().getAllMacros().collectAsState(initial = emptyList())

    val modifierMachine = remember { ModifierStateMachine() }
    var ctrlLatchState by remember { mutableStateOf(ModifierLatchState.OFF) }
    var altLatchState by remember { mutableStateOf(ModifierLatchState.OFF) }
    var shiftLatchState by remember { mutableStateOf(ModifierLatchState.OFF) }
    val isCtrlActive = ctrlLatchState.isActive
    val isAltActive = altLatchState.isActive
    val isShiftActive = shiftLatchState.isActive

    fun syncModifierStates() {
        ctrlLatchState = modifierMachine.ctrlState
        altLatchState = modifierMachine.altState
        shiftLatchState = modifierMachine.shiftState
    }

    fun consumeLatchedModifiers() {
        modifierMachine.consumeAfterKeyPress()
        syncModifierStates()
    }

    // If no tabs remain open, navigate to Saved Sessions
    LaunchedEffect(tabs) {
        if (tabs.isEmpty()) {
            onNavigateToSavedSessions()
        }
        com.example.data.agents.AgentRepository.shared.syncFromTabs(tabs)
    }

    // Persistent typography, notification & shortcuts.yml settings
    LaunchedEffect(Unit) {
        TerminalFontManager.init(context)
        TerminalNotificationManager.init(context)
        com.example.data.shortcuts.ShortcutsYamlManager.init(context)
    }
    val typographyConfig by TerminalFontManager.configFlow.collectAsState()
    val notificationConfig by TerminalNotificationManager.configFlow.collectAsState()
    val paletteTriggerConfig by com.example.data.shortcuts.ShortcutsYamlManager.triggerConfigFlow.collectAsState()
    val yamlShortcuts by com.example.data.shortcuts.ShortcutsYamlManager.shortcutsFlow.collectAsState()
    val latestInAppAlert by TerminalNotificationManager.latestInAppAlert.collectAsState()

    // Synchronize OSC 9 policies, cursor style & remote macro lookup across tabs
    LaunchedEffect(tabs, notificationConfig.osc9PolicyConfig, typographyConfig.cursorStyle, allMacros) {
        tabs.forEach { tab ->
            tab.buffer.oscState.osc9PolicyConfig = notificationConfig.osc9PolicyConfig
            tab.buffer.cursorStyle = typographyConfig.cursorStyle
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
    var showCopyOutputSheet by remember { mutableStateOf(false) }
    var showPromptComposerSheet by remember { mutableStateOf(false) }
    var promptComposerInitialText by remember { mutableStateOf("") }
    var showGitReviewSheet by remember { mutableStateOf(false) }
    var showPortForwardingSheet by remember { mutableStateOf(false) }
    var showScrollbackSearchBar by remember { mutableStateOf(false) }
    var scrollbackSearchQuery by remember { mutableStateOf("") }
    var scrollbackSearchRegex by remember { mutableStateOf(false) }
    var scrollbackSearchIgnoreCase by remember { mutableStateOf(true) }
    var scrollbackSearchMatchIndex by remember { mutableIntStateOf(0) }
    var splitPaneLayout by remember { mutableStateOf(SplitPaneLayout.NONE) }
    var secondarySplitTabId by remember { mutableStateOf<String?>(null) }
    var showContextMenuPopup by remember { mutableStateOf(false) }
    var contextMenuOffset by remember { mutableStateOf(Offset.Zero) }
    var selectionRange by remember(activeTabId) { mutableStateOf<TerminalSelectionRange?>(null) }
    var pendingMultilinePasteText by remember { mutableStateOf<String?>(null) }
    var showCommandMenuOverlay by remember { mutableStateOf(false) }
    var commandMenuInitialTab by remember { mutableIntStateOf(0) }
    var showLocalCommandPalette by remember { mutableStateOf(false) }
    var showQuickCopyMenu by remember { mutableStateOf(false) }
    var pendingHyperlinkConfirmation by remember { mutableStateOf<ResolvedHyperlink?>(null) }

    fun copyTextToClipboard(label: String, rawText: String) {
        val cleaned = rawText.trimEnd()
        if (cleaned.isEmpty()) {
            Toast.makeText(context, "Nothing to copy ($label is empty)", Toast.LENGTH_SHORT).show()
            return
        }
        val clipMgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipMgr?.setPrimaryClip(ClipData.newPlainText(label, cleaned))
        val lineCount = cleaned.lines().size
        Toast.makeText(
            context,
            "Copied $label ($lineCount ${if (lineCount == 1) "line" else "lines"})",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun launchCommandPalette() {
        if (onOpenCommandPalette != null) {
            onOpenCommandPalette()
        } else {
            showLocalCommandPalette = true
        }
    }

    fun executeShortcutEntry(entry: com.example.data.shortcuts.ShortcutEntry) {
        when (entry.type) {
            com.example.data.shortcuts.ShortcutPayloadType.ACTION -> {
                when (com.example.data.shortcuts.InAppActionId.fromId(entry.output)) {
                    com.example.data.shortcuts.InAppActionId.SPLIT_TERMINAL -> {
                        if (tabs.size >= 2) {
                            splitPaneLayout = when (splitPaneLayout) {
                                SplitPaneLayout.NONE -> SplitPaneLayout.HORIZONTAL
                                SplitPaneLayout.HORIZONTAL -> SplitPaneLayout.VERTICAL
                                SplitPaneLayout.VERTICAL -> SplitPaneLayout.NONE
                            }
                            if (splitPaneLayout != SplitPaneLayout.NONE && secondarySplitTabId == null) {
                                secondarySplitTabId = tabs.firstOrNull { it.id != activeTabId }?.id
                            }
                        } else {
                            val newTab = sessionManager.createTestingSession("Shell ${tabs.size + 1}")
                            secondarySplitTabId = newTab.id
                            splitPaneLayout = SplitPaneLayout.HORIZONTAL
                        }
                    }
                    com.example.data.shortcuts.InAppActionId.SEARCH_SCROLLBACK -> {
                        showScrollbackSearchBar = true
                    }
                    com.example.data.shortcuts.InAppActionId.VOICE_PROMPT_COMPOSER -> {
                        commandMenuInitialTab = 0
                        showCommandMenuOverlay = true
                    }
                    com.example.data.shortcuts.InAppActionId.CLEAR_TERMINAL -> {
                        activeTab?.buffer?.eraseScreen(2)
                        activeTab?.buffer?.cursorRow = 0
                        activeTab?.buffer?.cursorCol = 0
                        activeTab?.buffer?.markAllDirty()
                    }
                    else -> {
                        onExecuteGlobalShortcut?.invoke(entry)
                    }
                }
            }
            com.example.data.shortcuts.ShortcutPayloadType.ANSI -> {
                val bytes = com.example.data.shortcuts.ShortcutsYamlManager.resolveAnsiPayloadBytes(entry.output)
                sessionManager.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false)
            }
            com.example.data.shortcuts.ShortcutPayloadType.SNIPPET -> {
                val payload = if (entry.autoExecute) "${entry.output}\r" else entry.output
                sessionManager.sendTextToActiveTab(payload)
            }
        }
    }

    LaunchedEffect(initialSharedPrompt) {
        if (!initialSharedPrompt.isNullOrBlank()) {
            promptComposerInitialText = initialSharedPrompt
            showPromptComposerSheet = true
            onConsumeSharedPrompt()
        }
    }

    val fallbackOscFlow = remember { MutableStateFlow(OscSessionSnapshot()) }
    val oscSnapshot by (activeTab?.buffer?.oscState?.snapshot ?: fallbackOscFlow).collectAsState()

    val shortcutLabel = remember(paletteTriggerConfig) {
        paletteTriggerConfig.formatKeyboardShortcutBadge()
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
                            val ctrlCode = if (key in 'a'..'z') {
                                key.code - 96
                            } else if (key in 'A'..'Z') {
                                key.code - 64
                            } else {
                                key.code
                            }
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

    // Keep KittyHardwareCanvas rendered when showLocalCommandPalette is active so the terminal stays visible behind it
    val isModalOverlayActive = showThemeSheet ||
        showFontSelectionSheet ||
        showRenameDialog ||
        showCustomizeKeybarSheet ||
        showTranscriptSheet ||
        showCopyOutputSheet ||
        showPromptComposerSheet ||
        showGitReviewSheet ||
        showPortForwardingSheet ||
        showScrollbackSearchBar ||
        showCommandMenuOverlay

    // Guard focusRequester so it only runs when BasicTextField is attached in composition and no modal sheet or palette is active
    LaunchedEffect(activeTabId, activeTab != null, isModalOverlayActive, showLocalCommandPalette) {
        if (activeTab != null && !isModalOverlayActive && !showLocalCommandPalette) {
            activeTab.buffer.oscState.markTasks7501Seen()
            androidx.compose.runtime.withFrameNanos { }
            runCatching { focusRequester.requestFocus() }.let {}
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
            onOpenSettings = onOpenSettings,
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
                        primaryTask?.state == Osc7501State.ERROR || (lastExit != null && lastExit != 0) -> Color(
                            0xFFEF4444
                        )
                        primaryTask?.state == Osc7501State.WORKING -> Color(0xFF38BDF8)
                        primaryTask?.state == Osc7501State.DONE -> Color(0xFF10B981)
                        status21337.indicatorColorHex != null -> parseHexColorOrDefault(
                            status21337.indicatorColorHex,
                            Color(0xFFA855F7)
                        )
                        else -> Color(0xFF38BDF8)
                    }
                    val pillText = buildString {
                        when {
                            primaryTask != null -> {
                                append(primaryTask.app ?: primaryTask.id)
                                append(": ")
                                append(primaryTask.title ?: primaryTask.state.wireName)
                                primaryTask.progress?.let {
                                    append(" ($it%)")
                                    Unit
                                }
                            }
                            status21337.isActive -> {
                                append(status21337.status ?: status21337.detail ?: "Status")
                            }
                            currentCtx != null -> {
                                append("[${currentCtx.type}] ")
                                append(
                                    listOfNotNull(currentCtx.user, currentCtx.hostname).joinToString("@").ifEmpty {
                                        currentCtx.cwd ?: currentCtx.id
                                    }
                                )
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

                // Phase 19 Cross-Tab ADE Agents Pill
                val crossTabAgents = remember(tabs, oscSnapshot) {
                    com.example.data.agents.AgentRepository.buildCrossTabRecords(tabs)
                }
                val attentionAgentsCount = crossTabAgents.count { it.isAttentionNeeded }
                Surface(
                    onClick = onOpenAgents,
                    color = if (attentionAgentsCount > 0) {
                        Color(
                            0xFFF59E0B
                        ).copy(alpha = 0.2f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    border = BorderStroke(
                        1.dp,
                        if (attentionAgentsCount > 0) {
                            Color(
                                0xFFF59E0B
                            )
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        }
                    ),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("open_agents_screen_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (attentionAgentsCount > 0) "Agents ($attentionAgentsCount)" else "Agents",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (attentionAgentsCount > 0) {
                                Color(
                                    0xFFF59E0B
                                )
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Phase 21 Multi-Line Prompt Composer Button
                Surface(
                    onClick = {
                        promptComposerInitialText = ""
                        showPromptComposerSheet = true
                    },
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("open_prompt_composer_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Prompt",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Phase 21 Git Review Button
                Surface(
                    onClick = { showGitReviewSheet = true },
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("open_git_review_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Git",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Phase 22 SSH Port Forwarding (-L / -R) & Localhost Preview Button
                val activePortForwardsCount = activeTab?.portForwards?.collectAsState()?.value?.size ?: 0
                Surface(
                    onClick = { showPortForwardingSheet = true },
                    color = if (activePortForwardsCount > 0) {
                        Color(
                            0xFF0284C7
                        ).copy(alpha = 0.22f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("open_port_forwarding_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (activePortForwardsCount > 0) "Ports ($activePortForwardsCount)" else "Ports",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (activePortForwardsCount > 0) {
                                Color(
                                    0xFF38BDF8
                                )
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Phase 22 Split Pane Toggle Button (Side-by-Side / Stacked / Off)
                Surface(
                    onClick = {
                        splitPaneLayout = when (splitPaneLayout) {
                            SplitPaneLayout.NONE -> SplitPaneLayout.HORIZONTAL
                            SplitPaneLayout.HORIZONTAL -> SplitPaneLayout.VERTICAL
                            SplitPaneLayout.VERTICAL -> SplitPaneLayout.NONE
                        }
                        if (splitPaneLayout != SplitPaneLayout.NONE && secondarySplitTabId == null) {
                            val otherTab = tabs.firstOrNull { it.id != activeTabId }
                            secondarySplitTabId = otherTab?.id
                        }
                    },
                    color = if (splitPaneLayout != SplitPaneLayout.NONE) {
                        Color(
                            0xFF10B981
                        ).copy(alpha = 0.22f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("toggle_split_pane_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when (splitPaneLayout) {
                                SplitPaneLayout.NONE -> "Split"
                                SplitPaneLayout.HORIZONTAL -> "Split ◫"
                                SplitPaneLayout.VERTICAL -> "Split ⊟"
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (splitPaneLayout != SplitPaneLayout.NONE) {
                                Color(
                                    0xFF10B981
                                )
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Fast 1-Tap Quick Copy Toolbar Button & Dropdown Menu
                Box {
                    Surface(
                        onClick = { showQuickCopyMenu = true },
                        color = if (selectionRange != null) {
                            Color(
                                0xFF10B981
                            ).copy(alpha = 0.24f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        border = if (selectionRange != null) BorderStroke(1.dp, Color(0xFF10B981)) else null,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .height(26.dp)
                            .testTag("quick_copy_toolbar_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Quick Copy Output",
                                tint = if (selectionRange != null) {
                                    Color(
                                        0xFF10B981
                                    )
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (selectionRange != null) "Copy Sel" else "Copy",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selectionRange != null) {
                                    Color(
                                        0xFF10B981
                                    )
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showQuickCopyMenu,
                        onDismissRequest = { showQuickCopyMenu = false }
                    ) {
                        if (selectionRange != null && activeTab != null) {
                            DropdownMenuItem(
                                text = { Text("Copy Active Selection", fontWeight = FontWeight.Bold) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                onClick = {
                                    showQuickCopyMenu = false
                                    val sel = selectionRange
                                    if (sel != null) {
                                        val selectedText = TerminalSelectionController.extractSelectedText(
                                            activeTab.buffer,
                                            sel
                                        )
                                        copyTextToClipboard("Selection", selectedText)
                                        selectionRange = null
                                    }
                                },
                                modifier = Modifier.testTag("quick_copy_active_selection")
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Copy Last Command Output", fontWeight = FontWeight.SemiBold) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Terminal,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = {
                                showQuickCopyMenu = false
                                activeTab?.let { tab ->
                                    val lastCmdOut = com.example.kitty.TerminalTextExtractor.extractText(
                                        buffer = tab.buffer,
                                        scope = com.example.kitty.ExtractionScope.LastCommandOutput,
                                        options = com.example.kitty.ExtractionOptions(
                                            joinSoftWrappedRows = true,
                                            trimTrailingWhitespace = true
                                        )
                                    ).ifBlank {
                                        com.example.kitty.TerminalTextExtractor.extractText(
                                            buffer = tab.buffer,
                                            scope = com.example.kitty.ExtractionScope.VisibleScreen,
                                            options = com.example.kitty.ExtractionOptions(
                                                joinSoftWrappedRows = true,
                                                trimTrailingWhitespace = true
                                            )
                                        )
                                    }
                                    copyTextToClipboard("Last Output", lastCmdOut)
                                }
                            },
                            modifier = Modifier.testTag("quick_copy_last_command_output")
                        )
                        DropdownMenuItem(
                            text = { Text("Copy Last Non-Empty Line") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = {
                                showQuickCopyMenu = false
                                activeTab?.let { tab ->
                                    val lastLine = com.example.kitty.TerminalTextExtractor.extractText(
                                        buffer = tab.buffer,
                                        scope = com.example.kitty.ExtractionScope.LastNLines(15),
                                        options = com.example.kitty.ExtractionOptions(
                                            joinSoftWrappedRows = true,
                                            trimTrailingWhitespace = true
                                        )
                                    ).lines().lastOrNull { it.isNotBlank() }.orEmpty()
                                    copyTextToClipboard("Last Line", lastLine)
                                }
                            },
                            modifier = Modifier.testTag("quick_copy_last_line")
                        )
                        DropdownMenuItem(
                            text = { Text("Copy Visible Screen") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.SelectAll,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = {
                                showQuickCopyMenu = false
                                activeTab?.let { tab ->
                                    val screenText = com.example.kitty.TerminalTextExtractor.extractText(
                                        buffer = tab.buffer,
                                        scope = com.example.kitty.ExtractionScope.VisibleScreen,
                                        options = com.example.kitty.ExtractionOptions(
                                            joinSoftWrappedRows = true,
                                            trimTrailingWhitespace = true
                                        )
                                    )
                                    copyTextToClipboard("Visible Screen", screenText)
                                }
                            },
                            modifier = Modifier.testTag("quick_copy_visible_screen")
                        )
                        DropdownMenuItem(
                            text = { Text("Select & Auto-Copy Cursor Line") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = {
                                showQuickCopyMenu = false
                                activeTab?.let { tab ->
                                    val targetRow = tab.buffer.cursorRow.coerceIn(
                                        0,
                                        (tab.buffer.rows - 1).coerceAtLeast(0)
                                    )
                                    val lineSel = TerminalSelectionController.selectLineAt(tab.buffer, targetRow)
                                    selectionRange = lineSel
                                    val lineText = TerminalSelectionController.extractSelectedText(tab.buffer, lineSel)
                                    copyTextToClipboard("Cursor Line", lineText)
                                }
                            },
                            modifier = Modifier.testTag("quick_copy_cursor_line")
                        )
                        DropdownMenuItem(
                            text = { Text("Advanced Copy & Command Blocks...") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Description,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = {
                                showQuickCopyMenu = false
                                showCopyOutputSheet = true
                            },
                            modifier = Modifier.testTag("quick_copy_open_sheet")
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Phase 22 Interactive Scrollback Search Button
                IconButton(
                    onClick = { showScrollbackSearchBar = !showScrollbackSearchBar },
                    modifier = Modifier
                        .size(30.dp)
                        .testTag("open_scrollback_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search Scrollback",
                        tint = if (showScrollbackSearchBar) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Spacer(modifier = Modifier.width(2.dp))

                // Command Palette Shortcut Button on Top Bar (controlled by Settings)
                if (paletteTriggerConfig.topBarButtonEnabled) {
                    Surface(
                        onClick = { launchCommandPalette() },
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
                                contentDescription = "Command Palette",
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
                }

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
                        runCatching { focusRequester.requestFocus() }.let {}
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

        // Phase 22 Interactive Scrollback Search Bar (Substring + Regex with Jump & Highlight)
        if (showScrollbackSearchBar && activeTab != null) {
            val activeBufferVersion by activeTab.buffer.versionFlow.collectAsState()
            val searchMatches = remember(
                activeTab.id,
                activeBufferVersion,
                scrollbackSearchQuery,
                scrollbackSearchRegex,
                scrollbackSearchIgnoreCase
            ) {
                ScrollbackSearchEngine.search(
                    buffer = activeTab.buffer,
                    query = scrollbackSearchQuery,
                    isRegex = scrollbackSearchRegex,
                    ignoreCase = scrollbackSearchIgnoreCase
                )
            }

            fun jumpToSearchMatch(targetIdx: Int) {
                if (searchMatches.isEmpty()) return
                val wrappedIdx = ((targetIdx % searchMatches.size) + searchMatches.size) % searchMatches.size
                scrollbackSearchMatchIndex = wrappedIdx
                val match = searchMatches[wrappedIdx]
                activeTab.buffer.scrollToAbsoluteRow(match.absoluteRow.toInt())
                val screenRow = (match.absoluteRow - (activeTab.buffer.totalScrolledRows - activeTab.buffer.scrollOffset))
                    .toInt()
                    .coerceIn(0, (activeTab.buffer.rows - 1).coerceAtLeast(0))
                selectionRange = TerminalSelectionRange(
                    start = TerminalCellCoord(col = match.startCol, row = screenRow),
                    end = TerminalCellCoord(col = (match.endColExclusive - 1).coerceAtLeast(match.startCol), row = screenRow)
                )
            }

            ScrollbackSearchBar(
                query = scrollbackSearchQuery,
                onQueryChange = { newQ ->
                    scrollbackSearchQuery = newQ
                    scrollbackSearchMatchIndex = 0
                },
                isRegex = scrollbackSearchRegex,
                onToggleRegex = {
                    scrollbackSearchRegex = !scrollbackSearchRegex
                    scrollbackSearchMatchIndex = 0
                },
                ignoreCase = scrollbackSearchIgnoreCase,
                onToggleIgnoreCase = {
                    scrollbackSearchIgnoreCase = !scrollbackSearchIgnoreCase
                    scrollbackSearchMatchIndex = 0
                },
                matchCount = searchMatches.size,
                activeMatchIndex = scrollbackSearchMatchIndex,
                onPreviousMatch = { jumpToSearchMatch(scrollbackSearchMatchIndex - 1) },
                onNextMatch = { jumpToSearchMatch(scrollbackSearchMatchIndex + 1) },
                onClose = { showScrollbackSearchBar = false }
            )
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

        // Persistent In-Terminal Mobile Reconnection Manager Status Banner
        val reconnectionState by sessionManager.reconnectionManager.state.collectAsState()
        activeTab?.reconnectController?.snapshot?.let { recon ->
            if (recon.phase == com.example.data.ssh.ReconnectPhase.SCHEDULED_RETRY ||
                recon.phase == com.example.data.ssh.ReconnectPhase.WAITING_FOR_NETWORK ||
                recon.phase == com.example.data.ssh.ReconnectPhase.RECONNECTING
            ) {
                val restoreCtx = sessionManager.reconnectionManager.getTabRestoreContext(activeTab.id)
                Surface(
                    color = Color(0xFF3B1D0A),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ssh_auto_reconnect_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val transportBadge = reconnectionState.activeTransport.label
                        val statusText = when (recon.phase) {
                            com.example.data.ssh.ReconnectPhase.WAITING_FOR_NETWORK ->
                                "Reconnection Manager ($transportBadge): Waiting for mobile signal (Attempt #${recon.attempt})..."
                            com.example.data.ssh.ReconnectPhase.RECONNECTING ->
                                "Reconnection Manager ($transportBadge): Restoring ${activeTab.host?.host.orEmpty()} (Attempt #${recon.attempt})..."
                            else ->
                                "Reconnection Manager ($transportBadge): Restoring session in ${recon.remainingSeconds}s (Attempt #${recon.attempt})..."
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = statusText,
                                color = Color(0xFFFDE68A),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            restoreCtx?.lastWorkingDirectory?.takeIf { it.isNotBlank() }?.let { cwd ->
                                Text(
                                    text = "Preserving directory: $cwd",
                                    color = Color(0xFFFDE68A).copy(alpha = 0.8f),
                                    fontSize = 9.5.sp
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = { sessionManager.triggerImmediateReconnect(activeTab.id) },
                                modifier = Modifier.testTag("reconnect_now_button")
                            ) {
                                Text(
                                    "Reconnect Now",
                                    color = Color(0xFF38BDF8),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            TextButton(
                                onClick = { sessionManager.cancelTabReconnect(activeTab.id) },
                                modifier = Modifier.testTag("reconnect_cancel_button")
                            ) {
                                Text("Cancel", color = Color(0xFFFCA5A5), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // Terminal Rendering Canvas with Medium-Hold & Swipe Left/Right navigation + Phase 14 Stationary Context Menu
        var holdDragAccumulatedX by remember { mutableFloatStateOf(0f) }
        var holdDragAccumulatedY by remember { mutableFloatStateOf(0f) }
        var holdSwipeHandled by remember { mutableStateOf(false) }
        var longPressTouchOffset by remember { mutableStateOf(Offset.Zero) }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .systemGestureExclusion()
                .pointerInput(tabs, activeTabId) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { startOffset ->
                            holdDragAccumulatedX = 0f
                            holdDragAccumulatedY = 0f
                            holdSwipeHandled = false
                            longPressTouchOffset = startOffset
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDragEnd = {
                            val outcome = resolveLongPressGestureOutcome(
                                touchOffset = longPressTouchOffset,
                                totalDragX = holdDragAccumulatedX,
                                totalDragY = holdDragAccumulatedY,
                                swipeAlreadyTriggered = holdSwipeHandled,
                                tabIds = tabs.map { it.id },
                                activeTabId = activeTabId
                            )
                            if (outcome is LongPressGestureOutcome.OpenContextMenu) {
                                contextMenuOffset = outcome.touchOffset
                                showContextMenuPopup = true
                            }
                            holdDragAccumulatedX = 0f
                            holdDragAccumulatedY = 0f
                            holdSwipeHandled = false
                        },
                        onDragCancel = {
                            holdDragAccumulatedX = 0f
                            holdDragAccumulatedY = 0f
                            holdSwipeHandled = false
                        },
                        onDrag = { change, dragAmount ->
                            if (holdSwipeHandled) return@detectDragGesturesAfterLongPress
                            holdDragAccumulatedX += dragAmount.x
                            holdDragAccumulatedY += dragAmount.y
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
            if (activeTab != null && !isModalOverlayActive) {
                val sendEnterAction: () -> Unit = {
                    sessionManager.sendKeyToActiveTab(
                        unicodeKey = KittyProtocol.KEY_ENTER,
                        shift = isShiftActive,
                        alt = isAltActive,
                        ctrl = isCtrlActive
                    )
                    consumeLatchedModifiers()
                    imeFieldValue = TextFieldValue(TERMINAL_IME_SENTINEL, TextRange(TERMINAL_IME_SENTINEL.length))
                }

                // Single-line sentinel input bridge for Android soft and hardware keyboards (supports non-Latin IME composition)
                BasicTextField(
                    value = imeFieldValue,
                    onValueChange = { newValue ->
                        if (newValue.text == TERMINAL_IME_SENTINEL &&
                            newValue.selection == TextRange(TERMINAL_IME_SENTINEL.length) &&
                            newValue.composition == null
                        ) {
                            return@BasicTextField
                        }
                        val shortcutChar = paletteTriggerConfig.shortcutKey.uppercase().firstOrNull() ?: 'P'
                        val rawDiff = if (newValue.text.startsWith(TERMINAL_IME_SENTINEL)) {
                            newValue.text.substring(TERMINAL_IME_SENTINEL.length)
                        } else {
                            newValue.text.replace(TERMINAL_IME_SENTINEL, "")
                        }
                        val matchesShortcut = paletteTriggerConfig.keyboardShortcutEnabled &&
                            rawDiff.length == 1 &&
                            rawDiff[0].uppercaseChar() == shortcutChar &&
                            (!paletteTriggerConfig.requiresCtrl || isCtrlActive) &&
                            (!paletteTriggerConfig.requiresAlt || isAltActive) &&
                            (!paletteTriggerConfig.requiresShift || isShiftActive)

                        if (matchesShortcut) {
                            modifierMachine.clearAll()
                            syncModifierStates()
                            launchCommandPalette()
                        } else {
                            val composeKey = if (rawDiff.length == 1) {
                                com.example.data.shortcuts.ShortcutsYamlManager.parseComposeKey(rawDiff)
                            } else {
                                null
                            }
                            val matchedYamlShortcut = if (composeKey != null && (isCtrlActive || isAltActive)) {
                                com.example.data.shortcuts.ShortcutsYamlManager.findMatchingShortcutByKeyChord(
                                    key = composeKey,
                                    ctrl = isCtrlActive,
                                    alt = isAltActive,
                                    shift = isShiftActive,
                                    isTerminalOpen = true,
                                    entries = yamlShortcuts
                                )
                            } else {
                                null
                            }

                            if (matchedYamlShortcut != null) {
                                modifierMachine.clearAll()
                                syncModifierStates()
                                executeShortcutEntry(matchedYamlShortcut)
                            } else {
                                processTerminalImeInput(
                                    newText = newValue.text,
                                    isCtrlActive = isCtrlActive,
                                    isAltActive = isAltActive,
                                    onClearModifiers = {
                                        consumeLatchedModifiers()
                                    },
                                    sessionManager = sessionManager
                                )
                            }
                        }
                        imeFieldValue = TextFieldValue(
                            text = TERMINAL_IME_SENTINEL,
                            selection = TextRange(TERMINAL_IME_SENTINEL.length),
                            composition = null
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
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
                            val shift = isShiftActive || keyEvent.isShiftPressed

                            // 1. Check configurable Command Palette launch shortcut
                            if (com.example.data.shortcuts.ShortcutsYamlManager.matchesPaletteLaunchTrigger(
                                    config = paletteTriggerConfig,
                                    key = keyEvent.key,
                                    ctrl = ctrl,
                                    alt = alt,
                                    shift = shift
                                )
                            ) {
                                modifierMachine.clearAll()
                                syncModifierStates()
                                launchCommandPalette()
                                return@onPreviewKeyEvent true
                            }

                            // 2. Check user & built-in shortcuts from shortcuts.yml
                            val matchedYamlEntry = com.example.data.shortcuts.ShortcutsYamlManager.findMatchingShortcutByKeyChord(
                                key = keyEvent.key,
                                ctrl = ctrl,
                                alt = alt,
                                shift = shift,
                                isTerminalOpen = true,
                                entries = yamlShortcuts
                            )
                            if (matchedYamlEntry != null) {
                                modifierMachine.clearAll()
                                syncModifierStates()
                                executeShortcutEntry(matchedYamlEntry)
                                return@onPreviewKeyEvent true
                            }

                            // Check HardwareKeyMapper for F1-F12, Shift+Tab, Numpad, Ctrl+Letter, Alt+Letter
                            val mappedHwBytes = HardwareKeyMapper.mapHardwareKeyToBytes(
                                key = keyEvent.key,
                                ctrl = ctrl,
                                alt = alt,
                                shift = shift
                            )
                            if (mappedHwBytes != null) {
                                sessionManager.sendBytesToActiveTab(mappedHwBytes, normalizeNewlinesToCr = false)
                                consumeLatchedModifiers()
                                imeFieldValue = TextFieldValue(
                                    text = TERMINAL_IME_SENTINEL,
                                    selection = TextRange(TERMINAL_IME_SENTINEL.length),
                                    composition = null
                                )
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
                                consumeLatchedModifiers()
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

                // Native Hardware-Accelerated Canvas with Phase 15 Selection, Mouse Mode, Scrollbar Thumb, and Phase 22 Split Panes
                val secondarySplitTab = remember(tabs, activeTabId, secondarySplitTabId, splitPaneLayout) {
                    if (splitPaneLayout == SplitPaneLayout.NONE) {
                        null
                    } else {
                        tabs.find { it.id == secondarySplitTabId && it.id != activeTabId }
                            ?: tabs.firstOrNull { it.id != activeTabId }
                    }
                }

                @Composable
                fun RenderPrimaryCanvas(paneModifier: Modifier) {
                    KittyHardwareCanvas(
                        buffer = activeTab.buffer,
                        theme = activeTab.theme,
                        fontSizeSp = typographyConfig.fontSizeSp,
                        typeface = activeTypeface,
                        lineSpacingMultiplier = typographyConfig.lineSpacingMultiplier,
                        invertScrollDirection = typographyConfig.invertScrollDirection,
                        selectionRange = selectionRange,
                        onSelectionChanged = { newSel ->
                            selectionRange = newSel
                            if (newSel != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onSelectionFinished = { finishedSel ->
                            val selectedText = TerminalSelectionController.extractSelectedText(
                                activeTab.buffer,
                                finishedSel
                            )
                            if (selectedText.isNotBlank()) {
                                val clipMgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipMgr?.setPrimaryClip(ClipData.newPlainText("VT-Neo Selection", selectedText))
                                Toast.makeText(
                                    context,
                                    "Auto-copied selection (${selectedText.length} chars)",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onFontSizeChanged = { TerminalFontManager.updateConfig(context, fontSizeSp = it) },
                        onPtyResize = { cols, rows, widthPx, heightPx ->
                            activeTab.updatePtySize(cols, rows, widthPx, heightPx)
                        },
                        onAlternateScreenScroll = { linesDelta, col, row ->
                            sessionManager.sendAlternateScreenScrollToActiveTab(linesDelta, col, row)
                        },
                        onSendRawBytes = { bytes ->
                            sessionManager.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false)
                        },
                        onHyperlinkTapped = { resolvedLink ->
                            pendingHyperlinkConfirmation = resolvedLink
                        },
                        onTap = {
                            runCatching { focusRequester.requestFocus() }.let {}
                            keyboardController?.show()
                        },
                        modifier = paneModifier
                    )
                }

                @Composable
                fun RenderSecondarySplitPane(paneModifier: Modifier) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = paneModifier.testTag("secondary_split_pane")
                    ) {
                        if (secondarySplitTab != null) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Split Pane: ${secondarySplitTab.title}",
                                            fontSize = 11.sp,
                                            lineHeight = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 8.dp)
                                        )
                                        Surface(
                                            onClick = {
                                                val prevActive = activeTab.id
                                                secondarySplitTabId = prevActive
                                                sessionManager.selectTab(secondarySplitTab.id)
                                            },
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                                            border = BorderStroke(
                                                1.dp,
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                            ),
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier.testTag("split_pane_focus_button")
                                        ) {
                                            Text(
                                                text = "Focus",
                                                fontSize = 11.sp,
                                                lineHeight = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                                KittyHardwareCanvas(
                                    buffer = secondarySplitTab.buffer,
                                    theme = secondarySplitTab.theme,
                                    fontSizeSp = typographyConfig.fontSizeSp,
                                    typeface = activeTypeface,
                                    lineSpacingMultiplier = typographyConfig.lineSpacingMultiplier,
                                    invertScrollDirection = typographyConfig.invertScrollDirection,
                                    onFontSizeChanged = { TerminalFontManager.updateConfig(context, fontSizeSp = it) },
                                    onPtyResize = { cols, rows, widthPx, heightPx ->
                                        secondarySplitTab.updatePtySize(cols, rows, widthPx, heightPx)
                                    },
                                    onSendRawBytes = { bytes ->
                                        secondarySplitTab.stdinFlow.emitBytes(bytes, normalizeNewlinesToCr = false)
                                    },
                                    onTap = {
                                        val prevActive = activeTab.id
                                        secondarySplitTabId = prevActive
                                        sessionManager.selectTab(secondarySplitTab.id)
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(16.dp)
                                ) {
                                    Text(
                                        text = "No Second Tab Open for Split View",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Button(
                                        onClick = {
                                            val newTab = sessionManager.duplicateTab(activeTab.id)
                                                ?: sessionManager.createTestingSession("${activeTab.title} (2)", activeTab.theme)
                                            secondarySplitTabId = newTab.id
                                            sessionManager.selectTab(activeTab.id)
                                        },
                                        modifier = Modifier.testTag("split_pane_open_second_tab_button")
                                    ) {
                                        Text("Open Second Split Tab", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("split_pane_container")
                ) {
                    val useSideBySide = splitPaneLayout == SplitPaneLayout.HORIZONTAL ||
                        (splitPaneLayout == SplitPaneLayout.VERTICAL && maxWidth >= 840.dp && maxHeight < 480.dp)
                    when {
                        splitPaneLayout == SplitPaneLayout.NONE -> {
                            RenderPrimaryCanvas(Modifier.fillMaxSize())
                        }
                        useSideBySide -> {
                            Row(modifier = Modifier.fillMaxSize()) {
                                RenderPrimaryCanvas(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                                RenderSecondarySplitPane(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                        else -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                RenderPrimaryCanvas(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                )
                                RenderSecondarySplitPane(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                // Phase 14 Stationary Long-Press Context Menu Popup
                DropdownMenu(
                    expanded = showContextMenuPopup,
                    onDismissRequest = { showContextMenuPopup = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Copy output...", fontWeight = FontWeight.SemiBold) },
                        leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                        onClick = {
                            showContextMenuPopup = false
                            showCopyOutputSheet = true
                        },
                        modifier = Modifier.testTag("context_menu_copy_output")
                    )
                    DropdownMenuItem(
                        text = {
                            val isBracketed = activeTab.buffer.bracketedPasteMode
                            Text(if (isBracketed) "Paste (Bracketed 2004)" else "Paste")
                        },
                        leadingIcon = { Icon(Icons.Default.ContentPaste, contentDescription = null) },
                        onClick = {
                            showContextMenuPopup = false
                            val clipMgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clipText = clipMgr?.primaryClip?.getItemAt(
                                0
                            )?.coerceToText(context)?.toString().orEmpty()
                            if (clipText.isNotEmpty()) {
                                val bracketed = activeTab.buffer.bracketedPasteMode
                                if (TerminalPasteHelper.requiresMultilineWarning(clipText, bracketed)) {
                                    pendingMultilinePasteText = clipText
                                } else {
                                    val payload = TerminalPasteHelper.formatPastePayload(clipText, bracketed)
                                    sessionManager.sendBytesToActiveTab(payload, normalizeNewlinesToCr = false)
                                }
                            }
                        },
                        modifier = Modifier.testTag("context_menu_paste")
                    )
                    DropdownMenuItem(
                        text = { Text("Select on screen") },
                        leadingIcon = { Icon(Icons.Default.SelectAll, contentDescription = null) },
                        onClick = {
                            showContextMenuPopup = false
                            val targetRow = activeTab.buffer.cursorRow.coerceIn(
                                0,
                                (activeTab.buffer.rows - 1).coerceAtLeast(0)
                            )
                            selectionRange = TerminalSelectionController.selectLineAt(activeTab.buffer, targetRow)
                        },
                        modifier = Modifier.testTag("context_menu_select_on_screen")
                    )
                    DropdownMenuItem(
                        text = { Text("Search scrollback") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        onClick = {
                            showContextMenuPopup = false
                            showScrollbackSearchBar = true
                        },
                        modifier = Modifier.testTag("context_menu_search_scrollback")
                    )
                }

                // Phase 15 On-Canvas Selection Action Pill (Copy / Share / Clear)
                selectionRange?.let { activeSel ->
                    Surface(
                        color = Color(0xEE181B24),
                        shape = RoundedCornerShape(20.dp),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                            .testTag("canvas_selection_action_bar")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            TextButton(
                                onClick = {
                                    val selectedText = TerminalSelectionController.extractSelectedText(
                                        activeTab.buffer,
                                        activeSel
                                    )
                                    if (selectedText.isNotEmpty()) {
                                        val clipMgr = context.getSystemService(
                                            Context.CLIPBOARD_SERVICE
                                        ) as? ClipboardManager
                                        clipMgr?.setPrimaryClip(ClipData.newPlainText("VT-Neo Selection", selectedText))
                                        Toast.makeText(context, "Copied selection", Toast.LENGTH_SHORT).show()
                                    }
                                    selectionRange = null
                                },
                                modifier = Modifier.testTag("selection_bar_copy_button")
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = "Copy selection",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Copy", fontSize = 12.sp)
                            }
                            TextButton(
                                onClick = {
                                    val selectedText = TerminalSelectionController.extractSelectedText(
                                        activeTab.buffer,
                                        activeSel
                                    )
                                    if (selectedText.isNotEmpty()) {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, selectedText)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(shareIntent, "Share terminal selection")
                                        )
                                    }
                                    selectionRange = null
                                },
                                modifier = Modifier.testTag("selection_bar_share_button")
                            ) {
                                Icon(
                                    Icons.Default.Share,
                                    contentDescription = "Share selection",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Share", fontSize = 12.sp)
                            }
                            IconButton(
                                onClick = { selectionRange = null },
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("selection_bar_clear_button")
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Clear selection",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Phase 15 Floating Prompt Navigation (↑ / ↓ OSC 133 marks) and "Jump to bottom" pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 12.dp)
                ) {
                    if (oscSnapshot.commandBlocks.isNotEmpty()) {
                        Surface(
                            color = Color(0xDD181B24),
                            shape = RoundedCornerShape(16.dp),
                            shadowElevation = 4.dp
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        val currentTopAbs = (activeTab.buffer.totalScrolledRows - activeTab.buffer.scrollOffset).coerceAtLeast(
                                            0L
                                        )
                                        val prevMark = oscSnapshot.commandBlocks
                                            .map { it.promptStartRow }
                                            .filter { it < currentTopAbs }
                                            .maxOrNull()
                                            ?: oscSnapshot.commandBlocks.first().promptStartRow
                                        activeTab.buffer.scrollToAbsoluteRow(prevMark.toInt())
                                    },
                                    modifier = Modifier
                                        .size(36.dp)
                                        .testTag("jump_prev_prompt_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowUp,
                                        contentDescription = "Previous Command Prompt (OSC 133)",
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val currentTopAbs = (activeTab.buffer.totalScrolledRows - activeTab.buffer.scrollOffset).coerceAtLeast(
                                            0L
                                        )
                                        val nextMark = oscSnapshot.commandBlocks
                                            .map { it.promptStartRow }
                                            .filter { it > currentTopAbs }
                                            .minOrNull()
                                        if (nextMark != null) {
                                            activeTab.buffer.scrollToAbsoluteRow(nextMark.toInt())
                                        } else {
                                            activeTab.buffer.scrollOffset = 0
                                            activeTab.buffer.markAllDirty()
                                        }
                                    },
                                    modifier = Modifier
                                        .size(36.dp)
                                        .testTag("jump_next_prompt_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = "Next Command Prompt (OSC 133)",
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (activeTab.buffer.scrollOffset > 0) {
                        Surface(
                            color = Color(0xEE0284C7),
                            shape = RoundedCornerShape(18.dp),
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .clickable {
                                    activeTab.buffer.scrollOffset = 0
                                    activeTab.buffer.markAllDirty()
                                }
                                .testTag("jump_to_bottom_pill")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ArrowDownward,
                                    contentDescription = "Jump to bottom",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Jump to bottom (+${activeTab.buffer.scrollOffset})",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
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

        // Customisable Keybar above the touch keyboard with Phase 16 48dp ergonomics, Latch/Lock modifiers & Trackpad
        QuickKeysBar(
            keys = customKeys,
            isCtrlActive = isCtrlActive,
            onToggleCtrl = {
                modifierMachine.tapCtrl()
                syncModifierStates()
            },
            isAltActive = isAltActive,
            onToggleAlt = {
                modifierMachine.tapAlt()
                syncModifierStates()
            },
            ctrlLatchState = ctrlLatchState,
            altLatchState = altLatchState,
            shiftLatchState = shiftLatchState,
            onToggleShift = {
                modifierMachine.tapShift()
                syncModifierStates()
            },
            onKeySend = { unicodeKey ->
                val shortcutChar = paletteTriggerConfig.shortcutKey.uppercase().firstOrNull() ?: 'P'
                if (paletteTriggerConfig.keyboardShortcutEnabled &&
                    (!paletteTriggerConfig.requiresCtrl || isCtrlActive) &&
                    unicodeKey.toChar().uppercaseChar() == shortcutChar
                ) {
                    modifierMachine.clearAll()
                    syncModifierStates()
                    launchCommandPalette()
                    return@QuickKeysBar
                }
                sessionManager.sendKeyToActiveTab(
                    unicodeKey = unicodeKey,
                    shift = isShiftActive,
                    alt = isAltActive,
                    ctrl = isCtrlActive
                )
                consumeLatchedModifiers()
            },
            onTextSend = { text ->
                sessionManager.sendTextToActiveTab(text)
                consumeLatchedModifiers()
            },
            onRawBytesSend = { bytes ->
                sessionManager.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false)
                consumeLatchedModifiers()
            },
            onTriggerMacro = { macroId ->
                executeMacro(macroId)
            },
            pinnedShortcuts = yamlShortcuts.filter { it.pinToKeybar },
            onTriggerShortcutEntry = { entry ->
                executeShortcutEntry(entry)
            },
            showCommandPaletteButton = paletteTriggerConfig.keybarButtonEnabled,
            onOpenCommandPalette = { launchCommandPalette() },
            onOpenCustomize = {
                showCustomizeKeybarSheet = true
            }
        )
    }

    // Phase 14 Copy Output Sheet (Immutable Snapshot + Native Selection + Redact Secrets)
    if (showCopyOutputSheet && activeTab != null) {
        CopyOutputSheet(
            buffer = activeTab.buffer,
            onDismiss = { showCopyOutputSheet = false }
        )
    }

    // Phase 16 Multi-Line Paste Confirmation Dialog when Bracketed Paste Mode (2004) is OFF
    pendingMultilinePasteText?.let { multilineText ->
        val lineCount = TerminalPasteHelper.countPasteLines(multilineText)
        AlertDialog(
            onDismissRequest = { pendingMultilinePasteText = null },
            title = { Text("Multi-Line Paste Warning") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Bracketed Paste Mode (?2004) is currently OFF. Pasting $lineCount lines directly will execute each line immediately in the remote shell.",
                        fontSize = 13.sp
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = multilineText.take(360) + if (multilineText.length > 360) "\n…" else "",
                            fontSize = 11.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val textToSend = multilineText
                        pendingMultilinePasteText = null
                        val payload = TerminalPasteHelper.formatPastePayload(textToSend, bracketedPasteEnabled = false)
                        sessionManager.sendBytesToActiveTab(payload, normalizeNewlinesToCr = false)
                    },
                    modifier = Modifier.testTag("multiline_paste_confirm_button")
                ) {
                    Text("Paste $lineCount Lines")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingMultilinePasteText = null },
                    modifier = Modifier.testTag("multiline_paste_cancel_button")
                ) {
                    Text("Cancel")
                }
            },
            modifier = Modifier.testTag("multiline_paste_warning_dialog")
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
                        }.let {}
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
            } else {
                null
            },
            modifier = Modifier.testTag("osc9_message_box_dialog")
        )
    }

    // Voice Dictation, Multi-Line Paste & OSC Inspector Overlay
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

    // Fallback Global Command Palette when TerminalScreen is hosted standalone
    if (showLocalCommandPalette) {
        com.example.ui.palette.GlobalCommandPaletteOverlay(
            isTerminalOpen = tabs.isNotEmpty(),
            onExecuteEntry = { entry ->
                showLocalCommandPalette = false
                executeShortcutEntry(entry)
            },
            onOpenShortcutManager = {
                showLocalCommandPalette = false
                onOpenShortcutsManager()
            },
            onOpenVoiceAndPasteSheet = {
                showLocalCommandPalette = false
                commandMenuInitialTab = 0
                showCommandMenuOverlay = true
            },
            onDismiss = { showLocalCommandPalette = false }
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

    // Phase 21 Multi-Line Prompt Composer Modal Sheet
    if (showPromptComposerSheet && activeTab != null) {
        com.example.ui.composer.PromptComposerSheet(
            targetHostLabel = activeTab.host?.label?.ifBlank { activeTab.host.host } ?: activeTab.title,
            targetTabTitle = activeTab.title,
            targetAgentLabel = oscSnapshot.primaryTask7501?.let { "${it.app ?: "agent"} (${it.id})" },
            initialText = promptComposerInitialText,
            remoteCwd = oscSnapshot.currentDir1337 ?: oscSnapshot.currentContext3008?.cwd,
            onSendBracketedPayload = { bracketedPayload ->
                sessionManager.sendBytesToActiveTab(
                    bytes = bracketedPayload.toByteArray(Charsets.UTF_8),
                    normalizeNewlinesToCr = false
                )
            },
            onDismiss = { showPromptComposerSheet = false }
        )
    }

    // Phase 21 Git Review Surface Modal Sheet
    if (showGitReviewSheet && activeTab != null) {
        com.example.ui.review.GitReviewSheet(
            sessionManager = sessionManager,
            activeTab = activeTab,
            onOpenInCodeEditor = { filePath ->
                onOpenEditorWithPath(filePath)
            },
            onDismiss = { showGitReviewSheet = false }
        )
    }

    // Phase 22 SSH Port Forwarding (-L / -R) & Localhost Dev Preview Sheet
    if (showPortForwardingSheet && activeTab != null) {
        com.example.ui.portforward.PortForwardingSheet(
            sessionManager = sessionManager,
            activeTab = activeTab,
            onDismiss = { showPortForwardingSheet = false }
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

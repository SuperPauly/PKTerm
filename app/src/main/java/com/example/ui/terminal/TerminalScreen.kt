package com.example.ui.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.runtime.rememberCoroutineScope
import com.example.data.db.AppDatabase
import com.example.data.model.MacroStepType
import com.example.data.model.MacroEntity
import com.example.data.ssh.SessionManager
import com.example.kitty.KittyProtocol
import com.example.ui.components.CustomizeKeybarSheet
import com.example.ui.components.KeyType
import com.example.ui.components.KeybarDefaults
import com.example.ui.components.KeybarItem
import com.example.ui.components.KittyHardwareCanvas
import com.example.ui.components.QuickKeysBar
import com.example.ui.components.ThemeSelectorSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TerminalScreen(
    database: AppDatabase,
    sessionManager: SessionManager,
    onOpenMenu: () -> Unit,
    onOpenSftp: () -> Unit,
    onOpenEditor: () -> Unit,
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

    // Persistent typography & monospaced font settings
    LaunchedEffect(Unit) {
        TerminalFontManager.init(context)
    }
    val typographyConfig by TerminalFontManager.configFlow.collectAsState()
    val activeTypeface = remember(typographyConfig.fontId) {
        TerminalFontManager.getTypeface(context, typographyConfig.fontId)
    }

    var showThemeSheet by remember { mutableStateOf(false) }
    var showFontSelectionSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameInputText by remember { mutableStateOf("") }
    var showCustomizeKeybarSheet by remember { mutableStateOf(false) }
    var showTranscriptSheet by remember { mutableStateOf(false) }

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

    LaunchedEffect(activeTabId) {
        focusRequester.requestFocus()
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

        // Terminal Action Bar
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

                Spacer(modifier = Modifier.weight(1f))

                // Font sizing and typography controls
                IconButton(
                    onClick = {
                        val newSize = (typographyConfig.fontSizeSp - 0.5f).coerceAtLeast(8.5f)
                        TerminalFontManager.updateConfig(context, fontSizeSp = newSize)
                    },
                    modifier = Modifier.size(30.dp)
                ) {
                    Text("-", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                }

                Surface(
                    onClick = { showFontSelectionSheet = true },
                    color = Color.Transparent,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = "${String.format("%.1f", typographyConfig.fontSizeSp)}sp",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp)
                    )
                }

                IconButton(
                    onClick = {
                        val newSize = (typographyConfig.fontSizeSp + 0.5f).coerceAtMost(24f)
                        TerminalFontManager.updateConfig(context, fontSizeSp = newSize)
                    },
                    modifier = Modifier.size(30.dp)
                ) {
                    Text("+", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                }

                // Dedicated Font Selection & Typography button
                IconButton(
                    onClick = { showFontSelectionSheet = true },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FormatSize,
                        contentDescription = "Terminal Font & Line Spacing",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                }

                Spacer(modifier = Modifier.width(2.dp))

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
                        focusRequester.requestFocus()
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

        // Terminal Rendering Canvas with Hold & Swipe Left gesture detection
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                // Holding the terminal screen and swiping left navigates to the Menu page
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { /* Touch hold initiated */ },
                        onDrag = { change, dragAmount ->
                            if (dragAmount.x < -18f) {
                                change.consume()
                                onOpenMenu()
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
                        imeFieldValue = TextFieldValue(
                            text = TERMINAL_IME_SENTINEL,
                            selection = TextRange(TERMINAL_IME_SENTINEL.length)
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
                                    selection = TextRange(TERMINAL_IME_SENTINEL.length)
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
                    onFontSizeChanged = { TerminalFontManager.updateConfig(context, fontSizeSp = it) },
                    onPtyResize = { cols, rows, widthPx, heightPx ->
                        activeTab.sshClient?.resizePty(cols, rows, widthPx, heightPx)
                    },
                    onTap = {
                        focusRequester.requestFocus()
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
        // Can be dragged left & right to expose more keys, and reordered via customize button/sheet
        QuickKeysBar(
            keys = customKeys,
            isCtrlActive = isCtrlActive,
            onToggleCtrl = { isCtrlActive = !isCtrlActive },
            isAltActive = isAltActive,
            onToggleAlt = { isAltActive = !isAltActive },
            onKeySend = { unicodeKey ->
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
 * Processes text diffs from the Android soft keyboard IME bridge:
 * - Detects Backspace when the sentinel character (\u200B) is deleted.
 * - Converts any soft-keyboard newline (\n or \r) into an immediate KittyProtocol.KEY_ENTER (\r) command execution.
 * - Batches normal multi-character input or paste into a single SSH write instead of per-character loops.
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

    var ctrl = isCtrlActive
    var alt = isAltActive
    val batchBuilder = StringBuilder(payload.length)

    fun flushBatch() {
        if (batchBuilder.isNotEmpty()) {
            sessionManager.sendTextToActiveTab(batchBuilder.toString())
            batchBuilder.setLength(0)
        }
    }

    var i = 0
    while (i < payload.length) {
        val ch = payload[i]
        when {
            ch == '\r' || ch == '\n' -> {
                flushBatch()
                // Skip \n immediately following \r so \r\n only sends a single Enter
                if (ch == '\r' && i + 1 < payload.length && payload[i + 1] == '\n') {
                    i++
                }
                sessionManager.sendKeyToActiveTab(
                    unicodeKey = KittyProtocol.KEY_ENTER,
                    alt = alt,
                    ctrl = ctrl
                )
                if (ctrl || alt) {
                    ctrl = false
                    alt = false
                    onClearModifiers()
                }
            }
            ctrl -> {
                flushBatch()
                val ctrlCode = when (ch) {
                    in 'a'..'z' -> ch.code - 96
                    in 'A'..'Z' -> ch.code - 64
                    else -> ch.code
                }
                if (alt) {
                    sessionManager.sendBytesToActiveTab(byteArrayOf(27, ctrlCode.toByte()))
                } else {
                    sessionManager.sendBytesToActiveTab(byteArrayOf(ctrlCode.toByte()))
                }
                ctrl = false
                alt = false
                onClearModifiers()
            }
            alt -> {
                flushBatch()
                sessionManager.sendKeyToActiveTab(
                    unicodeKey = ch.code,
                    alt = true,
                    ctrl = false
                )
                alt = false
                onClearModifiers()
            }
            else -> {
                batchBuilder.append(ch)
            }
        }
        i++
    }
    flushBatch()
}


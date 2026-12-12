package com.example.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.example.core.contracts.VoiceControls
import com.example.core.terminal.TerminalSelectionRange
import com.example.data.model.MacroEntity
import com.example.data.model.SavedSessionEntity
import com.example.data.ssh.SessionManager
import com.example.data.ssh.executeReviewCommand
import com.example.feature.gitreview.GitReviewShell
import com.example.feature.terminal.PasteOutcome
import com.example.feature.terminal.SplitPaneLayout
import com.example.feature.terminal.SplitPaneSelection
import com.example.feature.terminal.TerminalActionBar
import com.example.feature.terminal.TerminalActionBarCallbacks
import com.example.feature.terminal.TerminalActionBarState
import com.example.feature.terminal.TerminalCanvasFont
import com.example.feature.terminal.TerminalCommandMenuHost
import com.example.feature.terminal.TerminalContextMenu
import com.example.feature.terminal.TerminalContextMenuActions
import com.example.feature.terminal.TerminalEmptyState
import com.example.feature.terminal.TerminalHoldActions
import com.example.feature.terminal.TerminalHoldGestureBox
import com.example.feature.terminal.TerminalHyperlinkDialog
import com.example.feature.terminal.TerminalImeBridge
import com.example.feature.terminal.TerminalInAppAlertBanner
import com.example.feature.terminal.TerminalKeyRouter
import com.example.feature.terminal.TerminalKeybar
import com.example.feature.terminal.TerminalKeybarActions
import com.example.feature.terminal.TerminalKeybarCustomizer
import com.example.feature.terminal.TerminalMessageBoxDialog
import com.example.feature.terminal.TerminalModifierLatches
import com.example.feature.terminal.TerminalMultilinePasteDialog
import com.example.feature.terminal.TerminalOsc52ReadBanner
import com.example.feature.terminal.TerminalOsc88ResumeBanner
import com.example.feature.terminal.TerminalOsc9MacroBanner
import com.example.feature.terminal.TerminalOsc9ProgressBar
import com.example.feature.terminal.TerminalOsc9SleepBanner
import com.example.feature.terminal.TerminalOsc9WaitKeyBanner
import com.example.feature.terminal.TerminalPaneContent
import com.example.feature.terminal.TerminalPlatform
import com.example.feature.terminal.TerminalPrimaryCanvas
import com.example.feature.terminal.TerminalPromptComposerHost
import com.example.feature.terminal.TerminalPromptNavPill
import com.example.feature.terminal.TerminalQuickCopyMenu
import com.example.feature.terminal.TerminalScrollbackSearch
import com.example.feature.terminal.TerminalScrollbackSearchState
import com.example.feature.terminal.TerminalSecondaryPane
import com.example.feature.terminal.TerminalSelectionPill
import com.example.feature.terminal.TerminalSessionSheets
import com.example.feature.terminal.TerminalSheetFlags
import com.example.feature.terminal.TerminalShortcutPort
import com.example.feature.terminal.copyText
import com.example.feature.terminal.cycleSplitPane
import com.example.feature.terminal.multilinePastePreview
import com.example.feature.terminal.resolveClipboardPaste
import com.example.feature.terminal.resolveSecondaryTabId
import com.example.feature.terminal.toPillModel
import com.example.kitty.KittyProtocol
import com.example.kitty.OscSessionSnapshot
import com.example.kitty.ResolvedHyperlink
import com.example.ui.components.KeyType
import com.example.ui.components.KeybarDefaults
import com.example.ui.components.KeybarItem
import com.example.ui.components.TerminalPasteHelper
import com.example.ui.components.TerminalSelectionController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@Composable
@Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
internal fun TerminalContent(
    promptHistory: com.example.ui.composer.PromptHistoryBinding,
    macros: Flow<List<MacroEntity>>,
    findMacro: suspend (String) -> MacroEntity?,
    savedSessions: Flow<List<SavedSessionEntity>>,
    sessionManager: SessionManager,
    voiceShell: VoiceControls,
    platform: TerminalPlatform,
    onOpenMenu: () -> Unit,
    onOpenSftp: () -> Unit,
    onOpenEditor: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenEditorWithPath: (String) -> Unit = { onOpenEditor() },
    onOpenAgents: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenShortcutsManager: () -> Unit = {},
    onOpenCommandPalette: (() -> Unit)? = null,
    onExecuteGlobalShortcut: ((com.example.data.shortcuts.ShortcutEntry) -> Unit)? = null,
    onNavigateToSavedSessions: () -> Unit = {},
    initialSharedPrompt: String? = null,
    onConsumeSharedPrompt: () -> Unit = {},
    pendingShortcut: com.example.data.shortcuts.ShortcutEntry? = null,
    onConsumeShortcut: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tabs by sessionManager.tabs.collectAsState()
    val activeTabId by sessionManager.activeTabId.collectAsState()
    val activeTab = sessionManager.getActiveTab()

    val allMacros by macros.collectAsState(initial = emptyList())

    val latches = remember { TerminalModifierLatches() }

    val terminalShell = remember { com.example.feature.terminal.TerminalShell() }
    LaunchedEffect(tabs) {
        terminalShell.dispatch(com.example.feature.terminal.TerminalEvent.TabsAvailable(tabs.isNotEmpty()), onNavigateToSavedSessions)
        com.example.data.agents.AgentRepository.shared.syncFromTabs(tabs)
    }

    // Persistent typography, notification & shortcuts.yml settings
    LaunchedEffect(Unit) {
        context.terminalFonts.init(context)
        context.terminalNotifications.init(context)
        (context.applicationContext as com.example.PkTermApplication).shortcutsStore.init(context)
    }
    val typographyConfig by context.terminalFonts.configFlow.collectAsState()
    val notificationConfig by context.terminalNotifications.configFlow.collectAsState()
    val paletteTriggerConfig by (context.applicationContext as com.example.PkTermApplication).shortcutsStore.triggerConfigFlow.collectAsState()
    val yamlShortcuts by (context.applicationContext as com.example.PkTermApplication).shortcutsStore.shortcutsFlow.collectAsState()
    val palette = remember(yamlShortcuts) { com.example.feature.palette.PaletteShell(yamlShortcuts) }
    val latestInAppAlert by context.terminalNotifications.latestInAppAlert.collectAsState()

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
        context.terminalFonts.getTypeface(context, typographyConfig.fontId)
    }

    val sheets = remember { TerminalSheetFlags() }
    val scrollbackSearch = remember { TerminalScrollbackSearchState() }
    var splitPaneLayout by remember { mutableStateOf(SplitPaneLayout.NONE) }
    var secondarySplitTabId by remember { mutableStateOf<String?>(null) }
    var showContextMenuPopup by remember { mutableStateOf(false) }
    var contextMenuOffset by remember { mutableStateOf(Offset.Zero) }
    var selectionRange by remember(activeTabId) { mutableStateOf<TerminalSelectionRange?>(null) }
    var pendingMultilinePasteText by remember { mutableStateOf<String?>(null) }
    var pendingHyperlinkConfirmation by remember { mutableStateOf<ResolvedHyperlink?>(null) }

    fun copyTextToClipboard(label: String, rawText: String) = platform.copyText(label, rawText)

    fun launchCommandPalette() {
        if (onOpenCommandPalette != null) {
            onOpenCommandPalette()
        } else {
            sheets.showLocalCommandPalette = true
        }
    }

    fun cycleSplit(createSession: (() -> String)? = null) {
        val next = cycleSplitPane(SplitPaneSelection(splitPaneLayout, secondarySplitTabId), tabs.map { it.id }, activeTabId, createSession)
        splitPaneLayout = next.layout
        secondarySplitTabId = next.secondaryTabId
    }

    fun executeShortcutEntry(entry: com.example.data.shortcuts.ShortcutEntry) = com.example.feature.palette.executePaletteShortcut(
        entry = entry,
        actions = mapOf(
            com.example.data.shortcuts.InAppActionId.SPLIT_TERMINAL to {
                cycleSplit { sessionManager.createTestingSession("Shell ${tabs.size + 1}").id }
            },
            com.example.data.shortcuts.InAppActionId.SEARCH_SCROLLBACK to { sheets.showScrollbackSearchBar = true },
            com.example.data.shortcuts.InAppActionId.VOICE_PROMPT_COMPOSER to {
                sheets.commandMenuInitialTab = 0
                sheets.showCommandMenuOverlay = true
            },
            com.example.data.shortcuts.InAppActionId.CLEAR_TERMINAL to {
                activeTab?.buffer?.let { buffer ->
                    buffer.eraseScreen(2)
                    buffer.cursorRow = 0
                    buffer.cursorCol = 0
                    buffer.markAllDirty()
                    Unit
                }
            },
        ),
        onUnhandledAction = { onExecuteGlobalShortcut?.invoke(entry) },
        sendBytes = { sessionManager.sendBytesToActiveTab(it, normalizeNewlinesToCr = false) },
        sendText = { sessionManager.sendTextToActiveTab(it) },
    )

    val consumeShortcut by rememberUpdatedState(onConsumeShortcut)
    LaunchedEffect(pendingShortcut) {
        if (pendingShortcut != null) {
            consumeShortcut()
            executeShortcutEntry(pendingShortcut)
        }
    }

    LaunchedEffect(initialSharedPrompt) {
        if (!initialSharedPrompt.isNullOrBlank()) {
            sheets.promptComposerInitialText = initialSharedPrompt
            sheets.showPromptComposerSheet = true
            onConsumeSharedPrompt()
        }
    }

    val fallbackOscFlow = remember { MutableStateFlow(OscSessionSnapshot()) }
    val oscSnapshot by (activeTab?.buffer?.oscState?.snapshot ?: fallbackOscFlow).collectAsState()

    val shortcutLabel = remember(paletteTriggerConfig) {
        paletteTriggerConfig.formatKeyboardShortcutBadge()
    }

    val keyRouter = TerminalKeyRouter(
        sessions = sessionManager,
        latches = latches,
        paletteConfig = paletteTriggerConfig,
        shortcuts = TerminalShortcutPort(
            match = { key, ctrl, alt, shift -> palette.matchingShortcut(key, ctrl, alt, shift, terminalOpen = true) },
            execute = { executeShortcutEntry(it) },
            openPalette = { launchCommandPalette() },
        ),
    )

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
            (findMacro(macroId) ?: allMacros.find { it.id == macroId })?.let { terminalShell.runMacro(sessionManager, it) }
        }
    }

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    // Keep KittyHardwareCanvas rendered when sheets.showLocalCommandPalette is active so the terminal stays visible behind it
    val isModalOverlayActive = sheets.isModalOverlayActive

    // Guard focusRequester so it only runs when BasicTextField is attached in composition and no modal sheet or palette is active
    LaunchedEffect(activeTabId, activeTab != null, isModalOverlayActive, sheets.showLocalCommandPalette) {
        if (activeTab != null && !isModalOverlayActive && !sheets.showLocalCommandPalette) {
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
            savedSessions = savedSessions,
            onOpenMenu = onOpenMenu,
            onOpenSettings = onOpenSettings,
            onNavigateToSavedSessions = onNavigateToSavedSessions
        )

        val crossTabAgents = remember(tabs, oscSnapshot) {
            com.example.data.agents.AgentRepository.buildCrossTabRecords(tabs)
        }
        val activePortForwardsCount = activeTab?.portForwards?.collectAsState()?.value?.size ?: 0
        TerminalActionBar(
            state = TerminalActionBarState(
                activeTab = activeTab,
                oscPill = oscSnapshot.toPillModel(),
                sbqueryEnabled = oscSnapshot.sbqueryEnabled,
                attentionAgentsCount = crossTabAgents.count { it.isAttentionNeeded },
                portForwardCount = activePortForwardsCount,
                splitPaneLayout = splitPaneLayout,
                searchOpen = sheets.showScrollbackSearchBar,
                paletteButtonEnabled = paletteTriggerConfig.topBarButtonEnabled,
                shortcutLabel = shortcutLabel,
            ),
            callbacks = TerminalActionBarCallbacks(
                onThemeClick = { sheets.showThemeSheet = true },
                onOscPillClick = {
                    sheets.commandMenuInitialTab = 3
                    sheets.showCommandMenuOverlay = true
                },
                onOpenAgents = onOpenAgents,
                onOpenPrompt = {
                    sheets.promptComposerInitialText = ""
                    sheets.showPromptComposerSheet = true
                },
                onOpenGit = { sheets.showGitReviewSheet = true },
                onOpenPorts = { sheets.showPortForwardingSheet = true },
                onCycleSplit = { cycleSplit() },
                onToggleSearch = { sheets.showScrollbackSearchBar = !sheets.showScrollbackSearchBar },
                onOpenPalette = { launchCommandPalette() },
                onClearScreen = {
                    activeTab?.buffer?.eraseScreen(2)
                    activeTab?.buffer?.cursorRow = 0
                    activeTab?.buffer?.cursorCol = 0
                    activeTab?.buffer?.markAllDirty()
                },
                onOpenTranscript = { sheets.showTranscriptSheet = true },
                onShowKeyboard = {
                    runCatching { focusRequester.requestFocus() }.let {}
                    keyboardController?.show()
                },
            ),
            quickCopy = {
                TerminalQuickCopyMenu(
                    activeTab = activeTab,
                    selectionRange = selectionRange,
                    onSelectionChange = { selectionRange = it },
                    onCopy = { label, text -> copyTextToClipboard(label, text) },
                    onOpenAdvancedCopy = { sheets.showCopyOutputSheet = true },
                )
            },
        )

        // Phase 22 Interactive Scrollback Search Bar (Substring + Regex with Jump & Highlight)
        if (sheets.showScrollbackSearchBar && activeTab != null) {
            TerminalScrollbackSearch(
                buffer = activeTab.buffer,
                state = scrollbackSearch,
                onSelect = { selectionRange = it },
                onClose = { sheets.showScrollbackSearchBar = false }
            )
        }

        // OSC 9;4 Progress Indicator Bar
        TerminalOsc9ProgressBar(oscSnapshot.progress9)

        // Security Confirmation Prompt for Remote Clipboard Read (OSC 52 ; c ; ?)
        oscSnapshot.pendingOsc52Read?.let { readReq ->
            if (notificationConfig.osc52ReadPromptEnabled) {
                TerminalOsc52ReadBanner(
                    selectionTarget = readReq.selectionTarget,
                    onDeny = { sessionManager.denyOsc52ClipboardRead() },
                    onAllow = { sessionManager.approveOsc52ClipboardRead() },
                )
            }
        }

        // Terminal Resume Protocol (OSC 88) Confirmation Banner
        oscSnapshot.resumeSpec88?.takeIf {
            !it.userDismissedPrompt && !it.isExpired() && notificationConfig.osc88ResumePromptEnabled
        }?.let { spec ->
            TerminalOsc88ResumeBanner(
                label = "${spec.label ?: spec.id}",
                command = spec.command,
                onLater = { sessionManager.dismissOsc88ResumePrompt() },
                onResume = { sessionManager.executeOsc88Resume() }
            )
        }

        // ConEmu OSC 9;1 Sleep Indicator Banner (when honored by policy)
        oscSnapshot.sleep9?.takeIf { it.durationMs > 0 }?.let { sleep ->
            TerminalOsc9SleepBanner(sleep) { activeTab?.buffer?.oscState?.clearSleep9() }
        }

        // ConEmu OSC 9;5 Wait for Key Non-Blocking Banner
        if (oscSnapshot.waitKey9.active) {
            TerminalOsc9WaitKeyBanner(
                message = oscSnapshot.waitKey9.message,
                onDismiss = { activeTab?.buffer?.oscState?.clearWaitKey9() },
                onContinue = {
                    activeTab?.buffer?.oscState?.clearWaitKey9()
                    sessionManager.sendKeyToActiveTab(KittyProtocol.KEY_ENTER)
                }
            )
        }

        // ConEmu OSC 9;6 Remote Macro Confirmation Banner
        oscSnapshot.pendingMacro9_6?.let { macroReq ->
            TerminalOsc9MacroBanner(
                macroName = macroReq.macroName,
                onIgnore = { activeTab?.buffer?.oscState?.consumeMacro9_6() },
                onRun = {
                    val req = activeTab?.buffer?.oscState?.consumeMacro9_6()
                    val targetMacroId = req?.macroId
                        ?: allMacros.find { it.allowRemoteTrigger && it.name.equals(macroReq.macroName, ignoreCase = true) }?.id
                    if (targetMacroId != null) {
                        executeMacro(targetMacroId)
                    }
                }
            )
        }

        // In-App OSC Notification Popup Banner (OSC 9, 99, 777, 52, 7501, 133)
        latestInAppAlert?.let { alert ->
            TerminalInAppAlertBanner(
                oscCode = alert.oscCode.toString(),
                title = alert.title,
                message = alert.message,
                onDismiss = { context.terminalNotifications.dismissInAppAlert() }
            )
        }

        // Persistent In-Terminal Mobile Reconnection Manager Status Banner
        val reconnectionState by sessionManager.reconnectionManager.state.collectAsState()
        val reconnectBanner = activeTab?.let {
            terminalShell.reconnectBanner(sessionManager, it, reconnectionState.activeTransport.label)
        }
        if (reconnectBanner != null) {
            com.example.feature.terminal.TerminalReconnectBanner(
                statusText = reconnectBanner.statusText,
                workingDirectory = reconnectBanner.workingDirectory,
                onReconnect = reconnectBanner.onReconnect,
                onCancel = reconnectBanner.onCancel,
            )
        }

        // Terminal Rendering Canvas with Medium-Hold & Swipe Left/Right navigation + Phase 14 Stationary Context Menu
        TerminalHoldGestureBox(
            tabIds = tabs.map { it.id },
            activeTabId = activeTabId,
            actions = TerminalHoldActions(
                onOpenContextMenu = {
                    contextMenuOffset = it
                    showContextMenuPopup = true
                },
                onSwitchTab = { sessionManager.selectTab(it) },
                onOpenMenu = onOpenMenu,
                onOpenSettings = onOpenSettings,
            ),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .systemGestureExclusion(),
        ) {
            if (activeTab != null && !isModalOverlayActive) {
                // Single-line sentinel input bridge for Android soft and hardware keyboards
                TerminalImeBridge(keyRouter, focusRequester)

                // Native Hardware-Accelerated Canvas with Phase 15 Selection, Mouse Mode, Scrollbar Thumb, and Phase 22 Split Panes
                val secondarySplitTab = remember(tabs, activeTabId, secondarySplitTabId, splitPaneLayout) {
                    resolveSecondaryTabId(splitPaneLayout, tabs.map { it.id }, activeTabId, secondarySplitTabId)
                        ?.let { id -> tabs.find { it.id == id } }
                }

                @Composable
                fun RenderPrimaryCanvas(paneModifier: Modifier) {
                    TerminalPrimaryCanvas(
                        tab = activeTab,
                        font = TerminalCanvasFont(
                            fontSizeSp = typographyConfig.fontSizeSp,
                            typeface = activeTypeface,
                            lineSpacingMultiplier = typographyConfig.lineSpacingMultiplier,
                            invertScrollDirection = typographyConfig.invertScrollDirection,
                            onFontSizeChanged = { context.terminalFonts.updateConfig(context, fontSizeSp = it) },
                        ),
                        selectionRange = selectionRange,
                        onSelectionChange = { selectionRange = it },
                        platform = platform,
                        onAlternateScreenScroll = { linesDelta, col, row ->
                            sessionManager.sendAlternateScreenScrollToActiveTab(linesDelta, col, row)
                        },
                        onSendRawBytes = { bytes ->
                            sessionManager.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false)
                        },
                        onHyperlinkTap = { pendingHyperlinkConfirmation = it },
                        onTap = {
                            runCatching { focusRequester.requestFocus() }.let {}
                            keyboardController?.show()
                        },
                        modifier = paneModifier,
                    )
                }

                @Composable
                fun RenderSecondarySplitPane(paneModifier: Modifier) {
                    TerminalSecondaryPane(
                        tab = secondarySplitTab,
                        font = TerminalCanvasFont(
                            fontSizeSp = typographyConfig.fontSizeSp,
                            typeface = activeTypeface,
                            lineSpacingMultiplier = typographyConfig.lineSpacingMultiplier,
                            invertScrollDirection = typographyConfig.invertScrollDirection,
                            onFontSizeChanged = { context.terminalFonts.updateConfig(context, fontSizeSp = it) },
                        ),
                        onFocus = { id ->
                            secondarySplitTabId = activeTab.id
                            sessionManager.selectTab(id)
                        },
                        onOpenSecondTab = {
                            secondarySplitTabId = terminalShell.openSecondSplitTab(sessionManager, activeTab)
                        },
                        modifier = paneModifier,
                    )
                }

                TerminalPaneContent(
                    layout = splitPaneLayout,
                    primary = { RenderPrimaryCanvas(it) },
                    secondary = { RenderSecondarySplitPane(it) },
                )

                // Phase 14 Stationary Long-Press Context Menu Popup
                TerminalContextMenu(
                    expanded = showContextMenuPopup,
                    bracketedPaste = activeTab.buffer.bracketedPasteMode,
                    onDismiss = { showContextMenuPopup = false },
                    actions = TerminalContextMenuActions(
                        onCopyOutput = { sheets.showCopyOutputSheet = true },
                        onPaste = {
                            when (val outcome = resolveClipboardPaste(platform.readClipboardText(), activeTab.buffer.bracketedPasteMode)) {
                                PasteOutcome.None -> Unit
                                is PasteOutcome.Confirm -> pendingMultilinePasteText = outcome.text
                                is PasteOutcome.Send ->
                                    sessionManager.sendBytesToActiveTab(outcome.payload, normalizeNewlinesToCr = false)
                            }
                        },
                        onSelectOnScreen = {
                            val targetRow = activeTab.buffer.cursorRow.coerceIn(
                                0,
                                (activeTab.buffer.rows - 1).coerceAtLeast(0)
                            )
                            selectionRange = TerminalSelectionController.selectLineAt(activeTab.buffer, targetRow)
                        },
                        onSearchScrollback = { sheets.showScrollbackSearchBar = true },
                    ),
                )

                selectionRange?.let { activeSel ->
                    TerminalSelectionPill(
                        buffer = activeTab.buffer,
                        selection = activeSel,
                        platform = platform,
                        onClear = { selectionRange = null },
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                    )
                }

                if (oscSnapshot.commandBlocks.isNotEmpty()) {
                    TerminalPromptNavPill(
                        buffer = activeTab.buffer,
                        promptMarks = oscSnapshot.commandBlocks.map { it.promptStartRow },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 12.dp),
                    )
                }
            } else {
                TerminalEmptyState(
                    onOpenSavedSessions = onNavigateToSavedSessions,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Customisable Keybar above the touch keyboard with Phase 16 48dp ergonomics, Latch/Lock modifiers & Trackpad
        TerminalKeybar(
            router = keyRouter,
            keys = customKeys,
            pinnedShortcuts = yamlShortcuts.filter { it.pinToKeybar },
            showPaletteButton = paletteTriggerConfig.keybarButtonEnabled,
            actions = TerminalKeybarActions(
                onTriggerMacro = { macroId -> executeMacro(macroId) },
                onTriggerShortcut = { entry -> executeShortcutEntry(entry) },
                onOpenPalette = { launchCommandPalette() },
                onOpenCustomize = { sheets.showCustomizeKeybarSheet = true },
            ),
        )
    }

    TerminalSessionSheets(sheets, activeTab, sessionManager)

    // Phase 16 Multi-Line Paste Confirmation Dialog when Bracketed Paste Mode (2004) is OFF
    pendingMultilinePasteText?.let { multilineText ->
        val lineCount = TerminalPasteHelper.countPasteLines(multilineText)
        TerminalMultilinePasteDialog(
            preview = multilinePastePreview(multilineText),
            lineCount = lineCount,
            onConfirm = {
                pendingMultilinePasteText = null
                val payload = TerminalPasteHelper.formatPastePayload(multilineText, bracketedPasteEnabled = false)
                sessionManager.sendBytesToActiveTab(payload, normalizeNewlinesToCr = false)
            },
            onCancel = { pendingMultilinePasteText = null },
        )
    }

    // OSC 8 Hyperlink Target Verification Dialog
    pendingHyperlinkConfirmation?.let { link ->
        TerminalHyperlinkDialog(
            displayText = link.displayText,
            uri = link.uri,
            onOpen = {
                val targetUri = link.uri
                pendingHyperlinkConfirmation = null
                platform.openUri(targetUri)
            },
            onCancel = { pendingHyperlinkConfirmation = null },
        )
    }

    // ConEmu OSC 9;2 In-App Queued Message Box Dialog
    oscSnapshot.messageBoxQueue9.firstOrNull()?.let { msgBox ->
        TerminalMessageBoxDialog(
            text = msgBox.text,
            queueSize = oscSnapshot.messageBoxQueue9.size,
            onOk = { activeTab?.buffer?.oscState?.dismissNextMessageBox9() },
            onDismissAll = { activeTab?.buffer?.oscState?.clearMessageBoxes9() },
        )
    }

    // Voice Dictation, Multi-Line Paste & OSC Inspector Overlay
    TerminalCommandMenuHost(sheets, activeTab, sessionManager, voiceShell, oscSnapshot, shortcutLabel)

    // Fallback Global Command Palette when TerminalContent is hosted standalone
    if (sheets.showLocalCommandPalette) {
        com.example.feature.palette.GlobalCommandPaletteOverlay(
            isTerminalOpen = tabs.isNotEmpty(),
            searchEntries = remember(palette, tabs.isNotEmpty()) {
                { query -> palette.search(query, tabs.isNotEmpty()) }
            },
            onExecuteEntry = { entry ->
                sheets.showLocalCommandPalette = false
                executeShortcutEntry(entry)
            },
            onOpenShortcutManager = {
                sheets.showLocalCommandPalette = false
                onOpenShortcutsManager()
            },
            onOpenVoiceAndPasteSheet = {
                sheets.showLocalCommandPalette = false
                sheets.commandMenuInitialTab = 0
                sheets.showCommandMenuOverlay = true
            },
            onDismiss = { sheets.showLocalCommandPalette = false }
        )
    }

    // Customize Keybar Order Bottom Sheet
    TerminalKeybarCustomizer(sheets, customKeys, allMacros) { newOrder ->
        customKeys = newOrder
        KeybarDefaults.saveKeyOrder(context, newOrder)
    }

    // Phase 21 Multi-Line Prompt Composer Modal Sheet
    TerminalPromptComposerHost(sheets, activeTab, oscSnapshot, promptHistory, sessionManager)

    // Phase 21 Git Review Surface Modal Sheet
    if (sheets.showGitReviewSheet && activeTab != null) {
        val reviewHost = activeTab.host
        val reviewShell = remember(sessionManager, reviewHost) {
            reviewHost?.let { host -> GitReviewShell { sessionManager.executeReviewCommand(host, it) } }
        }
        val reviewDirectory = oscSnapshot.currentDir1337 ?: oscSnapshot.currentContext3008?.cwd
        com.example.feature.gitreview.GitReviewSheet(
            shell = reviewShell,
            cwd = reviewDirectory,
            targetLabel = listOfNotNull(activeTab.title, reviewDirectory?.takeUnless(String::isBlank)).joinToString(" • "),
            onOpenInCodeEditor = { filePath ->
                onOpenEditorWithPath(filePath)
            },
            onDismiss = { sheets.showGitReviewSheet = false },
        )
    }
}

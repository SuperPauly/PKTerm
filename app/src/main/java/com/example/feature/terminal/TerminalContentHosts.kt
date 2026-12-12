package com.example.feature.terminal

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.core.terminal.TerminalSelectionRange
import com.example.data.agents.AgentRepository
import com.example.data.model.MacroEntity
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SessionTab
import com.example.kitty.KittyProtocol
import com.example.kitty.OscSessionSnapshot
import com.example.kitty.ResolvedHyperlink
import com.example.ui.components.TerminalPasteHelper
import com.example.ui.components.TerminalSelectionController

/** Top action bar with its quick-copy menu; every sheet toggle goes through [sheets]. */
@Composable
internal fun TerminalActionBarHost(
    sheets: TerminalSheetFlags,
    activeTab: SessionTab?,
    tabs: List<SessionTab>,
    oscSnapshot: OscSessionSnapshot,
    split: TerminalSplitState,
    platform: TerminalPlatform,
    selectionRange: TerminalSelectionRange?,
    onSelectionChange: (TerminalSelectionRange?) -> Unit,
    paletteButtonEnabled: Boolean,
    shortcutLabel: String,
    onOpenAgents: () -> Unit,
    onCycleSplit: () -> Unit,
    onOpenPalette: () -> Unit,
    onShowKeyboard: () -> Unit,
) {
    val crossTabAgents = remember(tabs, oscSnapshot) { AgentRepository.buildCrossTabRecords(tabs) }
    val activePortForwardsCount = activeTab?.portForwards?.collectAsState()?.value?.size ?: 0
    TerminalActionBar(
        state = TerminalActionBarState(
            activeTab = activeTab,
            oscPill = oscSnapshot.toPillModel(),
            sbqueryEnabled = oscSnapshot.sbqueryEnabled,
            attentionAgentsCount = crossTabAgents.count { it.isAttentionNeeded },
            portForwardCount = activePortForwardsCount,
            splitPaneLayout = split.layout,
            searchOpen = sheets.showScrollbackSearchBar,
            paletteButtonEnabled = paletteButtonEnabled,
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
            onCycleSplit = onCycleSplit,
            onToggleSearch = { sheets.showScrollbackSearchBar = !sheets.showScrollbackSearchBar },
            onOpenPalette = onOpenPalette,
            onClearScreen = { activeTab?.let { clearTerminalScreen(it) } },
            onOpenTranscript = { sheets.showTranscriptSheet = true },
            onShowKeyboard = onShowKeyboard,
        ),
        quickCopy = {
            TerminalQuickCopyMenu(
                activeTab = activeTab,
                selectionRange = selectionRange,
                onSelectionChange = onSelectionChange,
                onCopy = { label, text -> platform.copyText(label, text) },
                onOpenAdvancedCopy = { sheets.showCopyOutputSheet = true },
            )
        },
    )
}

/** Selection and prompt-navigation pills floating over the terminal canvas. */
@Composable
internal fun BoxScope.TerminalCanvasOverlays(
    tab: SessionTab,
    selection: TerminalSelectionRange?,
    oscSnapshot: OscSessionSnapshot,
    platform: TerminalPlatform,
    onClearSelection: () -> Unit,
) {
    selection?.let { activeSel ->
        TerminalSelectionPill(
            buffer = tab.buffer,
            selection = activeSel,
            platform = platform,
            onClear = onClearSelection,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
        )
    }
    if (oscSnapshot.commandBlocks.isNotEmpty()) {
        TerminalPromptNavPill(
            buffer = tab.buffer,
            promptMarks = oscSnapshot.commandBlocks.map { it.promptStartRow },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 12.dp),
        )
    }
}

/** Confirmation dialogs: multi-line paste (bracketed paste off), OSC 8 hyperlink target and OSC 9;2 message box. */
@Composable
internal fun TerminalContentDialogs(
    multilinePasteText: String?,
    hyperlink: ResolvedHyperlink?,
    oscSnapshot: OscSessionSnapshot,
    activeTab: SessionTab?,
    platform: TerminalPlatform,
    onSendBytes: (ByteArray) -> Unit,
    onDismissMultilinePaste: () -> Unit,
    onDismissHyperlink: () -> Unit,
) {
    multilinePasteText?.let { multilineText ->
        TerminalMultilinePasteDialog(
            preview = multilinePastePreview(multilineText),
            lineCount = TerminalPasteHelper.countPasteLines(multilineText),
            onConfirm = {
                onDismissMultilinePaste()
                onSendBytes(TerminalPasteHelper.formatPastePayload(multilineText, bracketedPasteEnabled = false))
            },
            onCancel = onDismissMultilinePaste,
        )
    }
    hyperlink?.let { link ->
        TerminalHyperlinkDialog(
            displayText = link.displayText,
            uri = link.uri,
            onOpen = {
                onDismissHyperlink()
                platform.openUri(link.uri)
            },
            onCancel = onDismissHyperlink,
        )
    }
    oscSnapshot.messageBoxQueue9.firstOrNull()?.let { msgBox ->
        TerminalMessageBoxDialog(
            text = msgBox.text,
            queueSize = oscSnapshot.messageBoxQueue9.size,
            onOk = { activeTab?.buffer?.oscState?.dismissNextMessageBox9() },
            onDismissAll = { activeTab?.buffer?.oscState?.clearMessageBoxes9() },
        )
    }
}

/** Long-press menu actions; a multi-line paste outside bracketed-paste mode is handed to [onConfirmPaste]. */
internal fun TerminalSheetFlags.terminalContextMenuActions(
    tab: SessionTab,
    platform: TerminalPlatform,
    sessions: SessionManager,
    onSelectionChange: (TerminalSelectionRange?) -> Unit,
    onConfirmPaste: (String) -> Unit,
) = TerminalContextMenuActions(
    onCopyOutput = { showCopyOutputSheet = true },
    onPaste = {
        when (val outcome = resolveClipboardPaste(platform.readClipboardText(), tab.buffer.bracketedPasteMode)) {
            PasteOutcome.None -> Unit
            is PasteOutcome.Confirm -> onConfirmPaste(outcome.text)
            is PasteOutcome.Send -> sessions.sendBytesToActiveTab(outcome.payload, normalizeNewlinesToCr = false)
        }
    },
    onSelectOnScreen = {
        val targetRow = tab.buffer.cursorRow.coerceIn(0, (tab.buffer.rows - 1).coerceAtLeast(0))
        onSelectionChange(TerminalSelectionController.selectLineAt(tab.buffer, targetRow))
    },
    onSearchScrollback = { showScrollbackSearchBar = true },
)

/** OSC banner buttons; "run macro" resolves the macro via [resolveOscMacroId] and hands the id to [runMacro]. */
internal fun terminalOscBannerActions(
    sessions: SessionManager,
    activeTab: SessionTab?,
    snapshot: OscSessionSnapshot,
    macros: List<MacroEntity>,
    runMacro: (String) -> Unit,
) = TerminalOscBannerActions(
    onDenyOsc52Read = { sessions.denyOsc52ClipboardRead() },
    onAllowOsc52Read = { sessions.approveOsc52ClipboardRead() },
    onDismissResume = { sessions.dismissOsc88ResumePrompt() },
    onResume = { sessions.executeOsc88Resume() },
    onSkipSleep = { activeTab?.buffer?.oscState?.clearSleep9() },
    onDismissWaitKey = { activeTab?.buffer?.oscState?.clearWaitKey9() },
    onContinueWaitKey = {
        activeTab?.buffer?.oscState?.clearWaitKey9()
        sessions.sendKeyToActiveTab(KittyProtocol.KEY_ENTER)
    },
    onIgnoreMacro = { activeTab?.buffer?.oscState?.consumeMacro9_6() },
    onRunMacro = {
        val req = activeTab?.buffer?.oscState?.consumeMacro9_6()
        macros.resolveOscMacroId(req?.macroId, snapshot.pendingMacro9_6?.macroName)?.let(runMacro)
    },
)

package com.example.feature.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Visibility flags and text drafts for the terminal's modal sheets, dialogs and overlays. */
internal class TerminalSheetFlags {
    var showThemeSheet by mutableStateOf(false)
    var showFontSelectionSheet by mutableStateOf(false)
    var showRenameDialog by mutableStateOf(false)
    var renameInputText by mutableStateOf("")
    var showCustomizeKeybarSheet by mutableStateOf(false)
    var showTranscriptSheet by mutableStateOf(false)
    var showCopyOutputSheet by mutableStateOf(false)
    var showPromptComposerSheet by mutableStateOf(false)
    var promptComposerInitialText by mutableStateOf("")
    var showGitReviewSheet by mutableStateOf(false)
    var showPortForwardingSheet by mutableStateOf(false)
    var showScrollbackSearchBar by mutableStateOf(false)
    var showCommandMenuOverlay by mutableStateOf(false)
    var commandMenuInitialTab by mutableIntStateOf(0)
    var showLocalCommandPalette by mutableStateOf(false)

    /** True while a modal surface owns focus, so the terminal IME field must not request it. */
    val isModalOverlayActive: Boolean
        get() = showThemeSheet ||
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
}

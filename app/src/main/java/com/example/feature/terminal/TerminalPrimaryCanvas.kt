package com.example.feature.terminal

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.example.core.terminal.TerminalSelectionRange
import com.example.data.ssh.SessionTab
import com.example.kitty.ResolvedHyperlink
import com.example.ui.components.KittyHardwareCanvas
import com.example.ui.components.TerminalSelectionController

private const val SELECTION_CLIP_LABEL = "VT-Neo Selection"

/** Focused-tab canvas: selection with haptics + auto-copy, PTY resize, input and hyperlink taps. */
@Composable
internal fun TerminalPrimaryCanvas(
    tab: SessionTab,
    font: TerminalCanvasFont,
    selectionRange: TerminalSelectionRange?,
    onSelectionChange: (TerminalSelectionRange?) -> Unit,
    platform: TerminalPlatform,
    onAlternateScreenScroll: (linesDelta: Int, col: Int, row: Int) -> Unit,
    onSendRawBytes: (ByteArray) -> Unit,
    onHyperlinkTap: (ResolvedHyperlink) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    KittyHardwareCanvas(
        buffer = tab.buffer,
        theme = tab.theme,
        fontSizeSp = font.fontSizeSp,
        typeface = font.typeface,
        lineSpacingMultiplier = font.lineSpacingMultiplier,
        invertScrollDirection = font.invertScrollDirection,
        selectionRange = selectionRange,
        onSelectionChanged = { newSel ->
            onSelectionChange(newSel)
            if (newSel != null) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        },
        onSelectionFinished = { finishedSel ->
            val selectedText = TerminalSelectionController.extractSelectedText(tab.buffer, finishedSel)
            if (selectedText.isNotBlank()) {
                platform.setClipboardText(SELECTION_CLIP_LABEL, selectedText)
                platform.showToast(terminalAutoCopyToast(selectedText))
            }
        },
        onFontSizeChanged = font.onFontSizeChanged,
        onPtyResize = { cols, rows, widthPx, heightPx -> tab.updatePtySize(cols, rows, widthPx, heightPx) },
        onAlternateScreenScroll = onAlternateScreenScroll,
        onSendRawBytes = onSendRawBytes,
        onHyperlinkTapped = onHyperlinkTap,
        onTap = onTap,
        modifier = modifier,
    )
}

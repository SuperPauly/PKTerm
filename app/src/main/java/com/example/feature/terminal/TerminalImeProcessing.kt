package com.example.feature.terminal

import com.example.data.ssh.SessionManager
import com.example.kitty.KittyProtocol

/**
 * Processes text diffs from the Android soft keyboard IME bridge and feeds them into the
 * Flow-based `stdin` input pipeline ([com.example.data.ssh.TerminalStdinFlow]):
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
    when (val input = decodeTerminalImeInput(newText)) {
        null -> return
        TerminalImeInput.Backspace -> sessionManager.sendKeyToActiveTab(
            unicodeKey = KittyProtocol.KEY_BACKSPACE,
            alt = isAltActive,
            ctrl = isCtrlActive
        )
        is TerminalImeInput.Text -> sessionManager.sendTextToActiveTab(
            text = input.payload,
            ctrl = isCtrlActive,
            alt = isAltActive
        )
    }
    if (isCtrlActive || isAltActive) {
        onClearModifiers()
    }
}

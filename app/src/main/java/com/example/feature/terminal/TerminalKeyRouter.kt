package com.example.feature.terminal

import com.example.data.shortcuts.CommandPaletteTriggerConfig
import com.example.data.shortcuts.ShortcutEntry
import com.example.data.shortcuts.ShortcutsYamlManager
import com.example.data.ssh.SessionManager
import com.example.kitty.KittyProtocol

/** Palette-owned shortcut lookup and execution, injected so the terminal slice never imports the palette slice. */
internal class TerminalShortcutPort(
    val match: (androidx.compose.ui.input.key.Key, Boolean, Boolean, Boolean) -> ShortcutEntry?,
    val execute: (ShortcutEntry) -> Unit,
    val openPalette: () -> Unit,
)

/** Routes soft-keyboard and keybar input to the palette, shortcuts or the active session. Hardware keys: see TerminalHardwareKeys.kt. */
internal class TerminalKeyRouter(
    internal val sessions: SessionManager,
    val latches: TerminalModifierLatches,
    internal val paletteConfig: CommandPaletteTriggerConfig,
    internal val shortcuts: TerminalShortcutPort,
) {
    internal val ctrl get() = latches.ctrl.isActive
    internal val alt get() = latches.alt.isActive
    internal val shift get() = latches.shift.isActive

    fun consumeModifiers() {
        latches.machine.consumeAfterKeyPress()
        latches.sync()
    }

    internal fun launchPalette() {
        latches.machine.clearAll()
        latches.sync()
        shortcuts.openPalette()
    }

    internal fun runShortcut(entry: ShortcutEntry) {
        latches.machine.clearAll()
        latches.sync()
        shortcuts.execute(entry)
    }

    /** Soft-keyboard Enter / IME action key. */
    fun sendEnter() {
        sessions.sendKeyToActiveTab(unicodeKey = KittyProtocol.KEY_ENTER, shift = shift, alt = alt, ctrl = ctrl)
        consumeModifiers()
    }

    /** Handles a changed IME field; [fullText] still carries the sentinel character. */
    fun onImeText(fullText: String) {
        val rawDiff = if (fullText.startsWith(TERMINAL_IME_SENTINEL)) {
            fullText.substring(TERMINAL_IME_SENTINEL.length)
        } else {
            fullText.replace(TERMINAL_IME_SENTINEL, "")
        }
        if (paletteConfig.matchesTerminalImeShortcut(rawDiff, ctrl, alt, shift)) {
            launchPalette()
            return
        }
        val composeKey = if (rawDiff.length == 1) ShortcutsYamlManager.parseComposeKey(rawDiff) else null
        val matched = if (composeKey != null && (ctrl || alt)) shortcuts.match(composeKey, ctrl, alt, shift) else null
        if (matched != null) {
            runShortcut(matched)
        } else {
            processTerminalImeInput(
                newText = fullText,
                isCtrlActive = ctrl,
                isAltActive = alt,
                onClearModifiers = ::consumeModifiers,
                sessionManager = sessions
            )
        }
    }

    /** Keybar key tap. */
    fun sendKey(unicodeKey: Int) {
        if (paletteConfig.matchesTerminalKeybarShortcut(unicodeKey, ctrl)) {
            launchPalette()
        } else {
            sessions.sendKeyToActiveTab(unicodeKey = unicodeKey, shift = shift, alt = alt, ctrl = ctrl)
            consumeModifiers()
        }
    }

    fun sendText(text: String) {
        sessions.sendTextToActiveTab(text)
        consumeModifiers()
    }

    fun sendRawBytes(bytes: ByteArray) {
        sessions.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false)
        consumeModifiers()
    }
}

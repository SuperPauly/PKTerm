package com.example.feature.terminal

import com.example.data.shortcuts.CommandPaletteTriggerConfig

internal fun CommandPaletteTriggerConfig.matchesTerminalImeShortcut(
    text: String,
    ctrl: Boolean,
    alt: Boolean,
    shift: Boolean
): Boolean = text.singleOrNull()?.let { matchesTerminalKeybarShortcut(it.code, ctrl) } == true &&
    (!requiresAlt || alt) && (!requiresShift || shift)

internal fun CommandPaletteTriggerConfig.matchesTerminalKeybarShortcut(key: Int, ctrl: Boolean): Boolean =
    keyboardShortcutEnabled && (!requiresCtrl || ctrl) &&
        key.toChar().uppercaseChar() == (shortcutKey.uppercase().firstOrNull() ?: 'P')

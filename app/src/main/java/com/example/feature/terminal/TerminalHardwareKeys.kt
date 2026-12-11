package com.example.feature.terminal

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.example.data.shortcuts.ShortcutsYamlManager
import com.example.kitty.KittyProtocol
import com.example.ui.components.HardwareKeyMapper

private val KITTY_KEYS: Map<Key, Int> = mapOf(
    Key.Enter to KittyProtocol.KEY_ENTER,
    Key.NumPadEnter to KittyProtocol.KEY_ENTER,
    Key.Backspace to KittyProtocol.KEY_BACKSPACE,
    Key.Delete to KittyProtocol.KEY_DELETE,
    Key.Tab to KittyProtocol.KEY_TAB,
    Key.Escape to KittyProtocol.KEY_ESCAPE,
    Key.DirectionUp to KittyProtocol.KEY_UP,
    Key.DirectionDown to KittyProtocol.KEY_DOWN,
    Key.DirectionLeft to KittyProtocol.KEY_LEFT,
    Key.DirectionRight to KittyProtocol.KEY_RIGHT,
    Key.MoveHome to KittyProtocol.KEY_HOME,
    Key.MoveEnd to KittyProtocol.KEY_END,
    Key.PageUp to KittyProtocol.KEY_PAGE_UP,
    Key.PageDown to KittyProtocol.KEY_PAGE_DOWN,
    Key.Insert to KittyProtocol.KEY_INSERT,
)

/** Kitty protocol key code for a non-printable hardware key, or null when the key is not mapped. */
internal fun kittyKeyFor(key: Key): Int? = KITTY_KEYS[key]

private class Mods(val ctrl: Boolean, val alt: Boolean, val shift: Boolean)

/** Hardware key handler. [afterSend] runs after a key was forwarded to the session. */
internal fun TerminalKeyRouter.onHardwareKey(event: KeyEvent, afterSend: () -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val mods = Mods(ctrl || event.isCtrlPressed, alt || event.isAltPressed, shift || event.isShiftPressed)
    return tryPalette(event.key, mods) ||
        tryShortcut(event.key, mods) ||
        tryHardwareBytes(event.key, mods, afterSend) ||
        tryKittyKey(event.key, mods, afterSend)
}

private fun TerminalKeyRouter.tryPalette(key: Key, m: Mods): Boolean {
    val hit = ShortcutsYamlManager.matchesPaletteLaunchTrigger(
        config = paletteConfig,
        key = key,
        ctrl = m.ctrl,
        alt = m.alt,
        shift = m.shift
    )
    if (hit) launchPalette()
    return hit
}

private fun TerminalKeyRouter.tryShortcut(key: Key, m: Mods): Boolean {
    val entry = shortcuts.match(key, m.ctrl, m.alt, m.shift) ?: return false
    runShortcut(entry)
    return true
}

private fun TerminalKeyRouter.tryHardwareBytes(key: Key, m: Mods, afterSend: () -> Unit): Boolean {
    val bytes = HardwareKeyMapper.mapHardwareKeyToBytes(key = key, ctrl = m.ctrl, alt = m.alt, shift = m.shift)
        ?: return false
    sessions.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false)
    consumeModifiers()
    afterSend()
    return true
}

private fun TerminalKeyRouter.tryKittyKey(key: Key, m: Mods, afterSend: () -> Unit): Boolean {
    val kittyKey = kittyKeyFor(key) ?: return false
    sessions.sendKeyToActiveTab(unicodeKey = kittyKey, shift = m.shift, alt = m.alt, ctrl = m.ctrl)
    consumeModifiers()
    afterSend()
    return true
}

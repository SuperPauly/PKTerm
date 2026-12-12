package com.example.feature.terminal

import androidx.compose.runtime.Composable
import com.example.data.shortcuts.ShortcutEntry
import com.example.ui.components.KeybarItem
import com.example.ui.components.QuickKeysBar

/** Non-input callbacks for the customisable keybar. */
internal class TerminalKeybarActions(
    val onTriggerMacro: (String) -> Unit,
    val onTriggerShortcut: (ShortcutEntry) -> Unit,
    val onOpenPalette: () -> Unit,
    val onOpenCustomize: () -> Unit,
)

/** Customisable keybar with Latch/Lock modifiers; key input is routed through [router]. */
@Composable
internal fun TerminalKeybar(
    router: TerminalKeyRouter,
    keys: List<KeybarItem>,
    pinnedShortcuts: List<ShortcutEntry>,
    showPaletteButton: Boolean,
    actions: TerminalKeybarActions,
) {
    val latches = router.latches
    QuickKeysBar(
        keys = keys,
        isCtrlActive = latches.ctrl.isActive,
        onToggleCtrl = { latches.tapCtrl() },
        isAltActive = latches.alt.isActive,
        onToggleAlt = { latches.tapAlt() },
        ctrlLatchState = latches.ctrl,
        altLatchState = latches.alt,
        shiftLatchState = latches.shift,
        onToggleShift = { latches.tapShift() },
        onKeySend = { unicodeKey -> router.sendKey(unicodeKey) },
        onTextSend = { text -> router.sendText(text) },
        onRawBytesSend = { bytes -> router.sendRawBytes(bytes) },
        onTriggerMacro = { macroId -> actions.onTriggerMacro(macroId) },
        pinnedShortcuts = pinnedShortcuts,
        onTriggerShortcutEntry = { entry -> actions.onTriggerShortcut(entry) },
        showCommandPaletteButton = showPaletteButton,
        onOpenCommandPalette = actions.onOpenPalette,
        onOpenCustomize = actions.onOpenCustomize
    )
}

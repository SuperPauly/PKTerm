package com.example.feature.terminal

import com.example.ui.components.TerminalPasteHelper

/** Control byte for a macro CTRL_COMBO key: a-z/A-Z -> 1..26, anything else unchanged. */
internal fun controlCodeFor(key: Char): Int = when (key) {
    in 'a'..'z' -> key.code - 'a'.code + 1
    in 'A'..'Z' -> key.code - 'A'.code + 1
    else -> key.code
}

internal sealed interface PasteOutcome {
    data object None : PasteOutcome
    data class Confirm(val text: String) : PasteOutcome
    class Send(val payload: ByteArray) : PasteOutcome
}

/** Decides what a clipboard paste should do: nothing, ask for confirmation, or send bytes. */
internal fun resolveClipboardPaste(clipText: String, bracketed: Boolean): PasteOutcome = when {
    clipText.isEmpty() -> PasteOutcome.None
    TerminalPasteHelper.requiresMultilineWarning(clipText, bracketed) -> PasteOutcome.Confirm(clipText)
    else -> PasteOutcome.Send(TerminalPasteHelper.formatPastePayload(clipText, bracketed))
}

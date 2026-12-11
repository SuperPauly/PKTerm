package com.example.feature.terminal

internal const val TERMINAL_IME_SENTINEL = "\u200B"

internal sealed interface TerminalImeInput {
    data object Backspace : TerminalImeInput
    data class Text(val payload: String) : TerminalImeInput
}

internal fun decodeTerminalImeInput(text: String): TerminalImeInput? = when {
    text.isEmpty() -> TerminalImeInput.Backspace
    text == TERMINAL_IME_SENTINEL -> null
    text.startsWith(TERMINAL_IME_SENTINEL) -> TerminalImeInput.Text(text.removePrefix(TERMINAL_IME_SENTINEL))
    else -> TerminalImeInput.Text(text.replace(TERMINAL_IME_SENTINEL, ""))
}

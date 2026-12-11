package com.example.feature.terminal

/** What a "copy" request should put on the clipboard and tell the user. */
internal data class TerminalCopyPlan(val text: String?, val toast: String)

internal fun terminalCopyPlan(label: String, rawText: String): TerminalCopyPlan {
    val cleaned = rawText.trimEnd()
    if (cleaned.isEmpty()) return TerminalCopyPlan(null, "Nothing to copy ($label is empty)")
    val lineCount = cleaned.lines().size
    return TerminalCopyPlan(cleaned, "Copied $label ($lineCount ${if (lineCount == 1) "line" else "lines"})")
}

internal fun terminalAutoCopyToast(selectedText: String): String =
    "Auto-copied selection (${selectedText.length} chars)"

/** Android effects the terminal UI needs (clipboard, toast, share, open link), injected so composables stay platform-free. */
internal interface TerminalPlatform {
    fun setClipboardText(label: String, text: String)

    fun readClipboardText(): String

    fun showToast(message: String)

    fun shareText(text: String, chooserTitle: String)

    fun openUri(uri: String)
}

/** Copies [rawText] (trailing whitespace trimmed) under [label] and reports the outcome with a toast. */
internal fun TerminalPlatform.copyText(label: String, rawText: String) {
    val plan = terminalCopyPlan(label, rawText)
    plan.text?.let { setClipboardText(label, it) }
    showToast(plan.toast)
}

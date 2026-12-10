package com.example.feature.palette

import androidx.compose.ui.input.key.Key
import com.example.core.contracts.CommandId
import com.example.core.contracts.CommandScope
import com.example.core.contracts.CommandSpec
import com.example.core.runtime.buildAppContributions
import com.example.data.shortcuts.InAppActionId
import com.example.data.shortcuts.PaletteCategory
import com.example.data.shortcuts.ShortcutEntry
import com.example.data.shortcuts.ShortcutPayloadType
import com.example.data.shortcuts.ShortcutsYamlManager

class PaletteShell(entries: List<ShortcutEntry>) {
    private val entriesById = entries.withIndex().associate { (index, entry) -> CommandId("shortcut:$index") to entry }
    private val registry = buildAppContributions(listOf(PalettePlugin(entriesById.map { (id, entry) -> entry.commandSpec(id) })))

    fun search(query: String, terminalOpen: Boolean): List<ShortcutEntry> {
        val result = PaletteReducer.reduce(state(terminalOpen), PaletteEvent.Search(query))
        return result.state.visibleCommands.map { entriesById.getValue(it.id) }
    }

    fun matchingShortcut(key: Key, ctrl: Boolean, alt: Boolean, shift: Boolean, terminalOpen: Boolean): ShortcutEntry? {
        if (!ctrl && !alt) return null
        val chord = "$ctrl+$alt+$shift+${key.keyCode}"
        return PaletteReducer.reduce(state(terminalOpen), PaletteEvent.Chord(chord)).execute?.let(entriesById::get)
    }

    private fun state(terminalOpen: Boolean): PaletteState = PaletteState(
        registry.commands,
        if (terminalOpen) setOf(CommandScope.TERMINAL) else emptySet(),
    )

    private fun chordId(chord: String): String? {
        val parts = chord.split('+').map(String::trim).filter(String::isNotEmpty)
        val key = parts.lastOrNull()?.let(ShortcutsYamlManager::parseComposeKey) ?: return null
        val ctrl = parts.any { it.equals("ctrl", true) || it.equals("control", true) }
        val alt = parts.any { it.equals("alt", true) || it.equals("opt", true) }
        val shift = parts.any { it.equals("shift", true) }
        return "$ctrl+$alt+$shift+${key.keyCode}"
    }

    private fun ShortcutEntry.commandSpec(id: CommandId): CommandSpec = CommandSpec(
        id = id,
        title = name.ifBlank { output.ifBlank { id.value } },
        subtitle = description,
        category = resolvedScope.tabTitle,
        keywords = setOf(output, shortcut),
        shortcutChord = chordId(shortcut),
        scopes = setOf(if (terminalOnly || resolvedScope == PaletteCategory.IN_SERVER) CommandScope.TERMINAL else CommandScope.GLOBAL),
        showInKeybar = pinToKeybar,
    )
}

fun executePaletteShortcut(
    entry: ShortcutEntry,
    actions: Map<InAppActionId, () -> Unit>,
    onUnhandledAction: () -> Unit,
    sendBytes: (ByteArray) -> Unit,
    sendText: (String) -> Unit,
) {
    when (entry.type) {
        ShortcutPayloadType.ACTION -> (actions[InAppActionId.fromId(entry.output)] ?: onUnhandledAction)()
        ShortcutPayloadType.ANSI -> sendBytes(ShortcutsYamlManager.resolveAnsiPayloadBytes(entry.output))
        ShortcutPayloadType.SNIPPET -> sendText(if (entry.autoExecute) "${entry.output}\r" else entry.output)
    }
}

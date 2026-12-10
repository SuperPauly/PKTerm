package com.example.feature.palette

import com.example.core.contracts.CommandId
import com.example.core.contracts.CommandScope
import com.example.core.contracts.CommandSpec

private val searchWhitespace = Regex("\\s+")

data class PaletteState(
    val commands: List<CommandSpec>,
    val scopes: Set<CommandScope>,
    val query: String = "",
) {
    val visibleCommands: List<CommandSpec>
        get() = commands.filter { command ->
            command.isAvailable(scopes) && command.matches(query)
        }
}

sealed interface PaletteEvent {
    data class Search(val query: String) : PaletteEvent
    data class Chord(val chord: String) : PaletteEvent
}

data class PaletteTransition(val state: PaletteState, val execute: CommandId? = null)

internal fun CommandSpec.isAvailable(scopes: Set<CommandScope>): Boolean =
    CommandScope.GLOBAL in this.scopes || this.scopes.any(scopes::contains)

private fun CommandSpec.matches(query: String): Boolean {
    val text = (listOf(title, subtitle, category) + keywords).joinToString(" ")
    return query.trim().split(searchWhitespace).all { token -> text.containsInOrder(token) }
}

private fun String.containsInOrder(query: String): Boolean {
    var start = 0
    for (character in query) {
        val index = indexOf(character, start, ignoreCase = true)
        if (index < 0) return false
        start = index + 1
    }
    return true
}

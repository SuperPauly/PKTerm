package com.example.feature.palette

import com.example.core.contracts.CommandId
import com.example.core.contracts.CommandScope
import com.example.core.contracts.CommandSpec
import org.junit.Assert.assertEquals
import org.junit.Test

class PaletteReducerTest {
    private val settings = CommandSpec(CommandId("settings"), "Open settings", shortcutChord = "Ctrl+Comma")
    private val terminal = CommandSpec(
        CommandId("terminal"),
        "Restart terminal",
        shortcutChord = "Ctrl+R",
        scopes = setOf(CommandScope.TERMINAL),
    )

    @Test
    fun `query matches ordered characters only within visible scopes`() {
        val state = PaletteState(listOf(settings, terminal), setOf(CommandScope.TERMINAL))
        val result = PaletteReducer.reduce(state, PaletteEvent.Search("rstrt trm"))

        assertEquals(listOf(terminal), result.state.visibleCommands)
        assertEquals(emptyList<CommandSpec>(), result.state.copy(scopes = emptySet()).visibleCommands)
    }

    @Test
    fun `chords respect current scope and normalize modifiers`() {
        val state = PaletteState(listOf(settings, terminal), emptySet())

        assertEquals(null, PaletteReducer.reduce(state, PaletteEvent.Chord("ctrl+r")).execute)
        assertEquals(settings.id, PaletteReducer.reduce(state, PaletteEvent.Chord("Ctrl + comma")).execute)
    }
}

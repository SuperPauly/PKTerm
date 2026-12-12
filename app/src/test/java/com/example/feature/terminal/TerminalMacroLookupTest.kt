package com.example.feature.terminal

import com.example.data.model.MacroEntity
import com.example.ui.components.KeyType
import com.example.ui.components.KeybarItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalMacroLookupTest {
    private fun macro(id: String, name: String, remote: Boolean = false, pinned: Boolean = false) = MacroEntity(
        id = id,
        name = name,
        shortcutLabel = "L-$id",
        stepsJson = "",
        addedToKeybar = pinned,
        allowRemoteTrigger = remote,
    )

    @Test
    fun `remote lookup matches name ignoring case and requires remote trigger`() {
        val macros = listOf(macro("a", "Deploy"), macro("b", "deploy", remote = true))
        assertEquals("b", macros.remoteMacroId("DEPLOY"))
        assertNull(macros.remoteMacroId("missing"))
        assertNull(listOf(macro("a", "Deploy")).remoteMacroId("Deploy"))
    }

    @Test
    fun `osc macro id prefers the requested id then falls back to the pending name`() {
        val macros = listOf(macro("b", "deploy", remote = true))
        assertEquals("x", macros.resolveOscMacroId("x", "deploy"))
        assertEquals("b", macros.resolveOscMacroId(null, "Deploy"))
        assertNull(macros.resolveOscMacroId(null, null))
    }

    @Test
    fun `keybar sync appends only missing pinned macros and returns null when nothing changes`() {
        val existing = KeybarItem(id = "macro_a", label = "L-a", type = KeyType.MACRO, macroId = "a")
        val other = KeybarItem(id = "k", label = "Esc", type = KeyType.KITTY_KEY, kittyKeyCode = 27)
        val macros = listOf(macro("a", "A", pinned = true), macro("b", "B", pinned = true), macro("c", "C"))

        val updated = keybarWithPinnedMacros(listOf(other, existing), macros)

        assertEquals(listOf(other, existing, KeybarItem("macro_b", "L-b", KeyType.MACRO, macroId = "b", colorHex = "#38BDF8")), updated)
        assertNull(keybarWithPinnedMacros(updated!!, macros))
    }
}

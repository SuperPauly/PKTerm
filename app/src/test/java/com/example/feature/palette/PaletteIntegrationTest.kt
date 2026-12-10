package com.example.feature.palette

import androidx.compose.ui.input.key.Key
import com.example.data.shortcuts.InAppActionId
import com.example.data.shortcuts.ShortcutEntry
import com.example.data.shortcuts.ShortcutPayloadType
import com.example.data.shortcuts.ShortcutsYamlCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaletteIntegrationTest {
    @Test
    fun `dispatch uses injected action handlers and preserves snippet submission`() {
        val action = ShortcutEntry(id = "action", name = "Settings", type = ShortcutPayloadType.ACTION, output = InAppActionId.OPEN_SETTINGS.actionId)
        val snippet = action.copy(type = ShortcutPayloadType.SNIPPET, output = "pwd", autoExecute = true)
        val calls = mutableListOf<String>()
        val handlers = mapOf<InAppActionId, () -> Unit>(InAppActionId.OPEN_SETTINGS to { calls += "settings" })

        for (entry in listOf(action, snippet)) {
            executePaletteShortcut(entry, handlers, { error("Unexpected action") }, { error("Unexpected bytes") }) { calls += it }
        }

        assertEquals(listOf("settings", "pwd\r"), calls)
    }

    @Test
    fun `yaml preserves multiline payload and resolves keyboard alias in context`() {
        val original = ShortcutEntry(
            id = "review",
            name = "Review",
            shortcut = " Control + Opt + R ",
            type = ShortcutPayloadType.SNIPPET,
            output = "first \"quoted\" line\nsecond \\x1b line",
            autoExecute = false,
            pinToKeybar = true,
        )
        val yaml = ShortcutsYamlCodec.serializeToYaml(listOf(original), emptyList())
        val entries = ShortcutsYamlCodec.parseFromYaml(yaml) { error("Existing ID must be preserved") }
        assertEquals(listOf(original), entries)

        val palette = PaletteShell(entries)
        assertNull(palette.matchingShortcut(Key.R, ctrl = true, alt = true, shift = false, terminalOpen = false))
        assertEquals(original, palette.matchingShortcut(Key.R, ctrl = true, alt = true, shift = false, terminalOpen = true))
    }
}

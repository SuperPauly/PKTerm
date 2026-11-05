package com.example.data.shortcuts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShortcutsYamlManagerTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `init removes only the generated legacy tmux shortcut`() {
        val shortcutsFile = File(context.filesDir, "shortcuts.yml")
        val tmuxShortcut = ShortcutEntry(
            id = "tmux_split_right",
            name = "Split Right",
            description = "Create side-by-side tmux pane",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Ctrl+R",
            type = ShortcutPayloadType.ANSI,
            output = "TMUX_SPLIT_RIGHT",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        )
        val customShortcut = ShortcutEntry(
            id = "custom-session-shortcut",
            name = "Custom session",
            description = "Keep this shortcut",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Ctrl+Alt+K",
            type = ShortcutPayloadType.SNIPPET,
            output = "custom command",
            autoExecute = false,
            pinToKeybar = true,
            terminalOnly = true
        )

        try {
            ShortcutsYamlManager.deleteShortcut(context, "tmux_split_right")
            ShortcutsYamlManager.deleteShortcut(context, "custom-session-shortcut")
            shortcutsFile.writeText(ShortcutsYamlManager.serializeToYaml(listOf(tmuxShortcut, customShortcut)))

            ShortcutsYamlManager.init(context)

            val saved = ShortcutsYamlManager.parseFromYaml(shortcutsFile.readText())
            assertFalse(saved.any { it.id == "tmux_split_right" })
            assertEquals(listOf(customShortcut), saved)
            assertEquals(saved, ShortcutsYamlManager.shortcutsFlow.value)
        } finally {
            shortcutsFile.delete()
        }
    }

    @Test
    fun `failed migration preserves the saved shortcuts and reports the failure`() {
        val shortcutsFile = ShortcutsYamlManager.getShortcutsYamlFile(context)
        val legacy = ShortcutEntry(
            id = "tmux_split_right",
            name = "Split Right",
            description = "Create side-by-side tmux pane",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Ctrl+R",
            type = ShortcutPayloadType.ANSI,
            output = "TMUX_SPLIT_RIGHT",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        )
        val custom = legacy.copy(id = "custom", name = "Keep me", output = "custom command")
        val original = ShortcutsYamlManager.serializeToYaml(listOf(legacy, custom))
        shortcutsFile.writeText(original)
        val blockedWrite = File(shortcutsFile.path + ".new")
        check(blockedWrite.mkdir())
        File(blockedWrite, "blocker").writeText("prevent replacement")
        try {
            ShortcutsYamlManager.init(context)
            assertEquals(original, shortcutsFile.readText())
            assertEquals(listOf(custom), ShortcutsYamlManager.shortcutsFlow.value)
            assertTrue(
                org.robolectric.shadows.ShadowLog.getLogsForTag("ShortcutsYamlManager")
                    .any { it.type == android.util.Log.ERROR && it.throwable != null }
            )
        } finally {
            blockedWrite.deleteRecursively()
            shortcutsFile.delete()
        }
    }

    @Test
    fun `init preserves a customized legacy shortcut`() {
        val shortcutsFile = File(context.filesDir, "shortcuts.yml")
        val customizedShortcut = ShortcutEntry(
            id = "tmux_split_right",
            name = "My right action",
            description = "User-defined action",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Ctrl+R",
            type = ShortcutPayloadType.SNIPPET,
            output = "my command",
            autoExecute = false,
            pinToKeybar = false,
            terminalOnly = true
        )

        try {
            ShortcutsYamlManager.deleteShortcut(context, "tmux_split_right")
            shortcutsFile.writeText(ShortcutsYamlManager.serializeToYaml(listOf(customizedShortcut)))

            ShortcutsYamlManager.init(context)

            assertEquals(listOf(customizedShortcut), ShortcutsYamlManager.shortcutsFlow.value)
            assertTrue(shortcutsFile.exists())
        } finally {
            shortcutsFile.delete()
        }
    }
}

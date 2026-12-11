package com.example.feature.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TerminalDestinationWiringTest {
    @Test
    fun `scrollback result navigation belongs to the terminal feature`() {
        val root = generateSequence(File(System.getProperty("user.dir").orEmpty())) { it.parentFile }
            .first { File(it, "app/src/main").exists() }
        val content = File(root, "app/src/main/java/com/example/ui/terminal/TerminalContent.kt").readText()
        assertTrue(content.contains("TerminalScrollbackSearch("))
        assertFalse(content.contains("fun jumpToSearchMatch("))
    }

    @Test
    fun `app destination uses feature terminal screen and retires legacy screen entry point`() {
        val root = generateSequence(File(System.getProperty("user.dir").orEmpty())) { it.parentFile }
            .first { File(it, "app/src/main").exists() }
        val appSource = File(root, "app/src/main/java/com/example/VtNeoApp.kt").readText()
        assertTrue(appSource.contains("com.example.feature.terminal.TerminalScreen"))
        assertFalse(appSource.contains("com.example.ui.terminal.TerminalScreen"))
        assertFalse(File(root, "app/src/main/java/com/example/ui/terminal/TerminalScreen.kt").exists())
        val screen = File(root, "app/src/main/java/com/example/feature/terminal/TerminalScreen.kt").readText()
        assertFalse("Terminal screen must not depend on the voice slice", screen.contains("com.example.feature.voice"))
    }
}

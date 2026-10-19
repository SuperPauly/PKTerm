package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.kitty.AnsiParser
import com.example.kitty.KittyProtocol
import com.example.kitty.TerminalBuffer
import com.example.theme.RainglowThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("KittySSH", appName)
    }

    @Test
    fun `verify kitty protocol keyboard progressive enhancement`() {
        val keyboardState = KittyProtocol.KeyboardState()
        assertEquals(0, keyboardState.currentFlags)

        keyboardState.pushFlags(KittyProtocol.FLAG_DISAMBIGUATE_ESCAPE_CODES or KittyProtocol.FLAG_REPORT_EVENT_TYPES)
        assertTrue(keyboardState.isFlagSet(KittyProtocol.FLAG_DISAMBIGUATE_ESCAPE_CODES))
        assertTrue(keyboardState.isFlagSet(KittyProtocol.FLAG_REPORT_EVENT_TYPES))

        // Key encoding test
        val encodedEnter = KittyProtocol.encodeKeyEvent(
            unicodeKey = KittyProtocol.KEY_ENTER,
            keyboardState = keyboardState
        )
        val str = String(encodedEnter, Charsets.UTF_8)
        assertTrue(str.startsWith("\u001b["))
        assertTrue(str.endsWith("u"))

        keyboardState.popFlags()
        assertEquals(0, keyboardState.currentFlags)
    }

    @Test
    fun `verify rainglow themes availability`() {
        assertTrue(RainglowThemes.allThemes.size >= 14)
        val aztec = RainglowThemes.getThemeById("aztec")
        assertEquals("Aztec", aztec.name)
        val tron = RainglowThemes.getThemeById("tron")
        assertEquals("Tron", tron.name)
        assertNotNull(tron.ansiCyan)
    }

    @Test
    fun `verify terminal buffer and ansi parsing`() {
        val buffer = TerminalBuffer(cols = 40, rows = 10)
        val parser = AnsiParser(buffer, RainglowThemes.Aztec)

        parser.processString("Hello KittySSH\r\n")
        assertEquals("Hello KittySSH", buffer.getVisibleRow(0).take(14).map { it.char }.joinToString(""))

        // Test TrueColor SGR
        parser.processString("\u001b[38;2;255;100;50mColored\u001b[0m")
        val cell = buffer.getVisibleRow(1)[0]
        assertEquals('C', cell.char)
        assertNotNull(cell.fgColor)
    }

    @Test
    fun `verify buffer resize and dirty rows bounds safety`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        assertEquals(24, buffer.dirtyRows.size)

        // Resize to larger rows (which previously caused ArrayIndexOutOfBoundsException: length=24; index=24)
        buffer.resize(100, 50)
        assertEquals(50, buffer.rows)
        assertEquals(100, buffer.cols)
        assertEquals(50, buffer.dirtyRows.size)

        // Calling markAllDirty should execute safely without exception
        buffer.markAllDirty()
        for (i in 0 until 50) {
            assertTrue(buffer.dirtyRows[i])
        }

        // Resize to smaller rows
        buffer.resize(40, 12)
        assertEquals(12, buffer.rows)
        assertEquals(12, buffer.dirtyRows.size)
        buffer.markAllDirty()
        for (i in 0 until 12) {
            assertTrue(buffer.dirtyRows[i])
        }
    }

    @Test
    fun `verify multitab session state persistence`() {
        val testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val sessionManager = com.example.data.ssh.SessionManager(testScope)

        val tab1 = sessionManager.getActiveTab()
        assertNotNull(tab1)
        sessionManager.sendTextToActiveTab("echo Tab1Content\r\n")

        // Create second tab
        val tab2 = sessionManager.createLocalSession("Second Tab", RainglowThemes.Tron)
        assertEquals(2, sessionManager.tabs.value.size)
        assertEquals(tab2.id, sessionManager.activeTabId.value)
        sessionManager.sendTextToActiveTab("echo Tab2Content\r\n")

        // Switch back to tab1
        sessionManager.selectTab(tab1!!.id)
        assertEquals(tab1.id, sessionManager.activeTabId.value)

        // Both buffers maintain their independent state
        assertNotNull(tab1.buffer)
        assertNotNull(tab2.buffer)
        assertEquals(RainglowThemes.Aztec.name, tab1.theme.name)
        assertEquals(RainglowThemes.Tron.name, tab2.theme.name)
    }

    @Test
    fun `verify customizable keybar keys and persistent ordering`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val defaultKeys = com.example.ui.components.KeybarDefaults.defaultKeys
        assertTrue(defaultKeys.any { it.label == "F1" })
        assertTrue(defaultKeys.any { it.label == "F12" })
        assertTrue(defaultKeys.any { it.label == "CTRL" })
        assertTrue(defaultKeys.any { it.label == "ALT" })
        assertTrue(defaultKeys.any { it.label == "ESC" })
        assertTrue(defaultKeys.any { it.label == "TAB" })

        // Test custom reordering and saving
        val reordered = defaultKeys.reversed()
        com.example.ui.components.KeybarDefaults.saveKeyOrder(context, reordered)

        val loaded = com.example.ui.components.KeybarDefaults.loadSavedKeyOrder(context)
        assertEquals(reordered.first().id, loaded.first().id)
        assertEquals(reordered.last().id, loaded.last().id)
    }

    @Test
    fun `verify transcript logging captures output with timestamps and saves to file`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val sessionManager = com.example.data.ssh.SessionManager(testScope)

        val tab = sessionManager.getActiveTab()
        assertNotNull(tab)
        assertTrue(tab!!.isLoggingEnabled)

        // Append text with ANSI escape codes
        tab.appendTranscript("\u001b[1;32mTest Command Output\u001b[0m\nSecond Line\n")

        val snapshot = tab.getTranscriptSnapshot()
        assertTrue(snapshot.isNotEmpty())
        assertTrue(snapshot.any { it.text.contains("Test Command Output") })
        // Check timestamps are present
        assertNotNull(snapshot.first().formattedTimestamp())
        assertNotNull(snapshot.first().formattedShortTime())

        // Generate transcript log
        val fullTranscript = com.example.data.ssh.TranscriptManager.generateTranscript(snapshot, tab.title)
        assertTrue(fullTranscript.contains("KittySSH Terminal Transcript Log"))
        assertTrue(fullTranscript.contains("Test Command Output"))

        // Save transcript to local text file
        val savedFile = com.example.data.ssh.TranscriptManager.saveTranscriptToFile(context, tab.title, fullTranscript)
        assertTrue(savedFile.exists())
        assertTrue(savedFile.length() > 0)
        val content = savedFile.readText(Charsets.UTF_8)
        assertTrue(content.contains("Test Command Output"))

        // Verify listing of saved transcripts
        val list = com.example.data.ssh.TranscriptManager.listSavedTranscripts(context)
        assertTrue(list.any { it.name == savedFile.name })
    }

    @Test
    fun `verify local file manager and directory operations for split pane sftp`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rootDir = com.example.data.ssh.LocalFileManager.getRootDirectory(context)
        assertTrue(rootDir.exists())
        assertTrue(rootDir.isDirectory)

        val items = com.example.data.ssh.LocalFileManager.listDirectory(rootDir)
        assertTrue(items.isNotEmpty())
        assertTrue(items.any { it.name == "client_config.json" })
        assertTrue(items.any { it.name == "deploy_app.sh" })

        // Create new local file
        val newFile = com.example.data.ssh.LocalFileManager.createFile(rootDir, "test_transfer.txt", "Transfer payload content")
        assertTrue(newFile.exists())
        assertEquals("Transfer payload content", newFile.readText(Charsets.UTF_8))

        // Create new local directory
        val subDir = com.example.data.ssh.LocalFileManager.createDirectory(rootDir, "test_dir")
        assertTrue(subDir.exists())
        assertTrue(subDir.isDirectory)

        // Delete test file
        val deleted = com.example.data.ssh.LocalFileManager.delete(newFile)
        assertTrue(deleted)
    }
}

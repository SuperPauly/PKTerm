package com.example

import com.example.data.model.DEFAULT_TERMINAL_TYPE
import com.example.data.model.KITTY_TERMINAL_TYPE
import com.example.data.model.SshHost
import com.example.data.ssh.PtyDimensions
import com.example.data.ssh.SessionTab
import com.example.data.ssh.SshClientManager
import com.example.data.ssh.SshHandshakeInfo
import com.example.data.ssh.SshService
import com.example.data.ssh.TerminalStdinFlow
import com.example.theme.RainglowThemes
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Collections

class Phase1PtyStdinTermTest {

    @Test
    fun `stdinFlow and SshClientManager preserve over 1000 rapid chunks in FIFO order without dropping`() = runBlocking {
        val totalEvents = 1_500 // Well above the legacy 512 DROP_OLDEST limit
        val receivedFromStdinFlow = Collections.synchronizedList(mutableListOf<ByteArray>())
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

        val stdinFlow = TerminalStdinFlow(
            scope = scope,
            coalesceWindowMs = 0L,
            onDispatchBytes = { bytes ->
                receivedFromStdinFlow.add(bytes)
            }
        )

        val expectedBuilder = ByteArrayOutputStream()
        for (i in 0 until totalEvents) {
            val line = "pkt-$i\r"
            expectedBuilder.write(line.toByteArray(Charsets.UTF_8))
            stdinFlow.emitBytes(line.toByteArray(Charsets.UTF_8))
        }
        stdinFlow.flushNow()

        // Wait briefly for Dispatchers.Default collector to drain all 1,500 chunks
        var attempts = 0
        while (synchronized(receivedFromStdinFlow) { receivedFromStdinFlow.sumOf { it.size } } < expectedBuilder.size() && attempts < 100) {
            delay(10)
            attempts++
        }

        val combinedStdinFlow = ByteArrayOutputStream()
        synchronized(receivedFromStdinFlow) {
            for (chunk in receivedFromStdinFlow) {
                combinedStdinFlow.write(chunk)
            }
        }
        assertEquals(
            "TerminalStdinFlow must not drop any of the $totalEvents rapid chunks",
            expectedBuilder.toString(Charsets.UTF_8.name()),
            combinedStdinFlow.toString(Charsets.UTF_8.name())
        )

        // Now verify SshClientManager.sendBytes queues >1,000 chunks even before attach/startWriting and drains 100% in order
        val host = SshHost(label = "TestHost", host = "127.0.0.1")
        val client = SshClientManager(
            hostConfig = host,
            onDataReceived = { _, _ -> },
            onStatusChanged = { _, _ -> }
        )

        val sshOutput = ByteArrayOutputStream()
        val expectedSshBytes = ByteArrayOutputStream()
        for (i in 0 until totalEvents) {
            val payload = "reply-$i\n".toByteArray(Charsets.UTF_8)
            expectedSshBytes.write(payload)
            client.sendBytes(payload)
        }

        client.attachOutputStreamForTest(sshOutput)

        var writeAttempts = 0
        while (client.bytesSent < expectedSshBytes.size().toLong() && writeAttempts < 100) {
            delay(10)
            writeAttempts++
        }

        assertEquals(expectedSshBytes.size().toLong(), client.bytesSent)
        assertEquals(
            "SshClientManager must write 100% of queued chunks in exact FIFO order",
            expectedSshBytes.toString(Charsets.UTF_8.name()),
            sshOutput.toString(Charsets.UTF_8.name())
        )

        client.disconnect()
        stdinFlow.close()
        scope.cancel()
    }

    @Test
    fun `resizePty called before Shell opens is preserved and re-sent instead of resetting to 80x24`() = runBlocking {
        val jsch = JSch()
        val dummySession = jsch.getSession("user", "127.0.0.1", 22)
        val appliedSizes = Collections.synchronizedList(mutableListOf<PtyDimensions>())
        var openedCols = -1
        var openedRows = -1
        var openedWidthPx = -1
        var openedHeightPx = -1
        var openedTerm = ""

        val host = SshHost(label = "ResizeRaceHost", host = "127.0.0.1")
        val client = SshClientManager(
            hostConfig = host,
            onDataReceived = { _, _ -> },
            onStatusChanged = { _, _ -> }
        )

        client.sessionConnectorOverride = {
            dummySession to SshHandshakeInfo(
                host = "127.0.0.1",
                port = 22,
                username = "user",
                serverVersion = "SSH-2.0-OpenSSH_9.6",
                clientVersion = "SSH-2.0-JSch",
                hostKeyAlgorithm = "ssh-ed25519",
                hostKeyFingerprintSha256 = "SHA256:test",
                hostKeyFingerprintMd5 = "MD5:test",
                authMethod = "password",
                handshakeLatencyMs = 5L
            )
        }
        client.shellChannelOpenerOverride = { _, term, cols, rows, widthPx, heightPx ->
            openedTerm = term
            openedCols = cols
            openedRows = rows
            openedWidthPx = widthPx
            openedHeightPx = heightPx
            null
        }
        client.onPtySizeApplied = { dims ->
            appliedSizes.add(dims)
        }

        // Simulate UI measuring the canvas (120x40, 1200x800) BEFORE connect(80, 24) opens the channel
        client.resizePty(cols = 120, rows = 40, widthPx = 1200, heightPx = 800)

        // Now connect() is invoked with default 80x24
        client.connect(initialCols = 80, initialRows = 24)

        assertEquals("Shell channel must open with pre-requested 120 cols, not 80", 120, openedCols)
        assertEquals("Shell channel must open with pre-requested 40 rows, not 24", 40, openedRows)
        assertEquals(1200, openedWidthPx)
        assertEquals(800, openedHeightPx)
        assertEquals("lastPtyCols must remain 120 after connect()", 120, client.lastPtyCols)
        assertEquals("lastPtyRows must remain 40 after connect()", 40, client.lastPtyRows)
        assertTrue(
            "Real size must also be re-sent once channel is open",
            appliedSizes.contains(PtyDimensions(120, 40, 1200, 800))
        )
        assertEquals(DEFAULT_TERMINAL_TYPE, openedTerm)

        // Also verify SessionTab.updatePtySize caches dimensions before sshClient is attached
        val tab = SessionTab(title = "Test", theme = RainglowThemes.Aztec)
        tab.updatePtySize(132, 48, 1320, 960)
        assertEquals(PtyDimensions(132, 48, 1320, 960), tab.requestedPtyDimensions)
        tab.closeResources()
        client.disconnect()
    }

    @Test
    fun `default TERM is xterm-256color while xterm-kitty remains opt-in`() {
        val defaultHost = SshHost(label = "DefaultHost", host = "10.0.0.1")
        assertEquals("xterm-256color", DEFAULT_TERMINAL_TYPE)
        assertEquals("xterm-256color", defaultHost.terminalType)
        assertEquals("xterm-256color", SshService.resolveTerminalType(defaultHost.terminalType))
        assertEquals("xterm-256color", SshService.resolveTerminalType(""))
        assertEquals("xterm-256color", SshService.resolveTerminalType(null))

        val defaultClient = SshClientManager(
            hostConfig = defaultHost,
            onDataReceived = { _, _ -> },
            onStatusChanged = { _, _ -> }
        )
        assertEquals("xterm-256color", defaultClient.effectiveTerminalType)

        val kittyHost = defaultHost.copy(terminalType = KITTY_TERMINAL_TYPE)
        val kittyClient = SshClientManager(
            hostConfig = kittyHost,
            onDataReceived = { _, _ -> },
            onStatusChanged = { _, _ -> }
        )
        assertEquals("xterm-kitty", kittyClient.effectiveTerminalType)
        assertEquals("xterm-kitty", SshService.resolveTerminalType(kittyHost.terminalType))
    }
}

package com.example

import com.example.core.terminal.HoldSwipeDestination
import com.example.core.terminal.LongPressCore.resolveMediumHoldSwipeDestination
import com.example.data.security.SshKeyGenerator
import com.example.data.ssh.SshService
import com.example.kitty.AnsiParser
import com.example.kitty.TerminalBuffer
import com.example.ui.components.NerdFontGlyphRenderer
import com.example.ui.components.computePinchZoomFontSize
import com.example.ui.components.computeTouchScrollRowDelta
import com.example.ui.terminal.TerminalOscNotification
import com.jcraft.jsch.JSch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExampleUnitTest {
    @Test
    fun testJschKeyGenerationAndIdentityLoading() {
        val jsch = JSch()
        assertNotNull(jsch.hostKeyRepository)

        val ed25519Key = SshKeyGenerator.generateKeyPair(
            type = SshKeyGenerator.KeyType.ED25519,
            comment = "vps@vtneo"
        )
        assertTrue(ed25519Key.publicKeyOpenSsh.contains("vps@vtneo"))
        assertTrue(ed25519Key.privateKeyPem.contains("PRIVATE KEY"))
        assertTrue(ed25519Key.fingerprintSha256.startsWith("SHA256:"))

        // Verify JSch can load the generated private & public key for authentication
        jsch.addIdentity(
            "test-ed25519",
            ed25519Key.privateKeyPem.toByteArray(Charsets.UTF_8),
            ed25519Key.publicKeyOpenSsh.toByteArray(Charsets.UTF_8),
            null
        )
        assertTrue(jsch.identityNames.contains("test-ed25519"))

        // Verify authorized_hosts & authorized_keys deployment command builder
        val installCmd = SshKeyGenerator.buildAuthorizedKeysInstallCommand(
            publicKeyOpenSsh = ed25519Key.publicKeyOpenSsh,
            targetMode = SshKeyGenerator.AuthorizedFileTarget.BOTH
        )
        assertTrue(installCmd.contains("~/.ssh/authorized_keys"))
        assertTrue(installCmd.contains("~/.ssh/authorized_hosts"))
        assertTrue(installCmd.contains("chmod 700 ~/.ssh"))
        assertTrue(installCmd.contains("chmod 600"))
    }

    @Test
    fun testInvertedPinchZoomAndScrollDirectionMath() {
        // Pinching inwards (zoomFactor < 1f) must INCREASE font size
        val increased = computePinchZoomFontSize(currentFontSizeSp = 14f, zoomFactor = 0.8f)
        assertTrue("Pinching inwards should increase font size, got $increased", increased > 14f)

        // Pinching outwards (zoomFactor > 1f) must DECREASE font size
        val decreased = computePinchZoomFontSize(currentFontSizeSp = 14f, zoomFactor = 1.25f)
        assertTrue("Pinching outwards should decrease font size, got $decreased", decreased < 14f)

        // Non-inverse vs inverse touch scroll row delta
        val nonInverse = computeTouchScrollRowDelta(panY = 40f, cellHeight = 20f, invertScrollDirection = false)
        val inverse = computeTouchScrollRowDelta(panY = 40f, cellHeight = 20f, invertScrollDirection = true)
        assertEquals(-2, nonInverse)
        assertEquals(2, inverse)
    }

    @Test
    fun testMediumHoldHorizontalSwipeNavigation() {
        val tabIds = listOf("tab-1", "tab-2", "tab-3")

        // Middle tab: left swipe goes to tab-1, right swipe goes to tab-3
        assertEquals(
            HoldSwipeDestination.SwitchToTab("tab-1"),
            resolveMediumHoldSwipeDestination(tabIds, "tab-2", dragDeltaX = -60f)
        )
        assertEquals(
            HoldSwipeDestination.SwitchToTab("tab-3"),
            resolveMediumHoldSwipeDestination(tabIds, "tab-2", dragDeltaX = 60f)
        )

        // First tab (no terminal to the left): left swipe goes to Main Menu
        assertEquals(
            HoldSwipeDestination.OpenMainMenu,
            resolveMediumHoldSwipeDestination(tabIds, "tab-1", dragDeltaX = -60f)
        )

        // Last tab (no terminal to the right): right swipe goes to Options/Settings
        assertEquals(
            HoldSwipeDestination.OpenOptionsSettings,
            resolveMediumHoldSwipeDestination(tabIds, "tab-3", dragDeltaX = 60f)
        )
    }

    @Test
    fun testOscNotificationsAndTmuxXtgettcapResponses() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        val receivedNotifications = mutableListOf<TerminalOscNotification>()
        val terminalResponses = mutableListOf<String>()
        var bellCount = 0

        val parser = AnsiParser(
            buffer = buffer,
            onBell = { bellCount++ },
            onOscNotification = { oscCode, title, message, uri, clipboardText ->
                receivedNotifications.add(
                    TerminalOscNotification(
                        oscCode = oscCode,
                        title = title,
                        message = message,
                        uri = uri,
                        clipboardText = clipboardText
                    )
                )
            },
            onResponseNeeded = { resp -> terminalResponses.add(String(resp, Charsets.UTF_8)) }
        )

        fun feed(str: String) {
            val bytes = str.toByteArray(Charsets.UTF_8)
            parser.processBytes(bytes, bytes.size)
        }

        // 1. Trigger Bell (\u0007)
        feed("\u0007")
        assertEquals(1, bellCount)

        // 2. Trigger OSC 9, 99, 777, 8 (hyperlink, no notification), and 52 notifications
        feed("\u001b]9;Build finished successfully\u0007")
        feed("\u001b]99;i=1:d=0;Deployment complete\u0007")
        feed("\u001b]777;notify;Alert;CPU high\u0007")
        feed("\u001b]8;;https://example.com\u0007Docs\u001b]8;;\u0007")
        feed("\u001b]52;c;SGVsbG8gV29ybGQ=\u0007")

        assertEquals(4, receivedNotifications.size)
        assertEquals(9, receivedNotifications[0].oscCode)
        assertEquals("Build finished successfully", receivedNotifications[0].message)
        assertEquals(99, receivedNotifications[1].oscCode)
        assertEquals("Deployment complete", receivedNotifications[1].message)
        assertEquals(777, receivedNotifications[2].oscCode)
        assertEquals("Alert", receivedNotifications[2].title)
        assertEquals("CPU high", receivedNotifications[2].message)
        assertEquals(52, receivedNotifications[3].oscCode)
        assertEquals("Hello World", receivedNotifications[3].message)
        assertEquals("https://example.com", buffer.resolveHyperlinkAt(0, 0)?.uri)

        // 3. Trigger tmux XTGETTCAP query for TN (terminal name -> 544e)
        feed("\u001bP+q544e\u001b\\")
        assertTrue(terminalResponses.any { it.contains("\u001bP1+r544e=") })

        // 4. Verify alternate screen + application cursor keys mode for journalctl/batcat/less
        feed("\u001b[?1049h\u001b[?1h")
        assertTrue(buffer.isAlternateBuffer)
        assertTrue(buffer.applicationCursorKeysMode)

        // 5. Verify xterm-kitty terminfo bootstrap script & Nerd Font glyph detection
        val terminfoCmd = SshService.buildXtermKittyTerminfoBootstrapCommand()
        assertTrue(terminfoCmd.contains("xterm-kitty"))
        assertTrue(terminfoCmd.contains("tic -x"))
        assertTrue(NerdFontGlyphRenderer.isNerdFontGlyph(0xE0A0.toChar()))
        assertFalse(NerdFontGlyphRenderer.isNerdFontGlyph('A'))
    }
}

package com.example.kitty

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import com.example.data.ssh.ReconnectPhase
import com.example.data.ssh.SshExitBannerFormatter
import com.example.data.ssh.SshReconnectController
import com.example.data.ssh.StdinEvent
import com.example.data.ssh.TerminalStdinFlow
import com.example.theme.RainglowThemes
import com.example.ui.components.GestureAction
import com.example.ui.components.HardwareKeyMapper
import com.example.ui.components.LongPressGestureOutcome
import com.example.ui.components.ModifierLatchState
import com.example.ui.components.ModifierStateMachine
import com.example.ui.components.TerminalGestureController
import com.example.ui.components.TerminalPasteHelper
import com.example.ui.components.TerminalSelectionController
import com.example.ui.components.TrackpadCursorAccumulator
import com.example.ui.components.resolveLongPressGestureOutcome
import com.example.ui.terminal.PromptStripper
import com.example.ui.terminal.SecretRedactor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Comprehensive unit test suite covering Phases 14, 15, 16, and 17:
 * - Phase 14: Stationary long-press context menu disambiguation, secret redaction, prompt stripping, and CopyOutputSheet helpers.
 * - Phase 15: Unified gesture routing (normal vs. SGR mouse mode 1000/1002/1006, two-finger scroll override) and wide-char-safe word/line selection.
 * - Phase 16: Tap-to-latch / double-tap-to-lock modifier state machine, hardware keyboard mapper (Shift+Tab, F1-F12, Ctrl+C), trackpad cursor accumulator, and bracketed paste helper.
 * - Phase 17: Jittered exponential backoff reconnect controller, network loss/recovery transitions, auto-resume command resolution, and SSH channel exit-status / exit-signal banner formatting with OSC 7501 task cleanup.
 */
class Phase14To17Test {

    // =========================================================================
    // Phase 14 Tests: Long-Press Context Menu Disambiguation & Secret Redaction
    // =========================================================================

    @Test
    fun phase14_stationaryLongPressRelease_opensContextMenu() {
        val touchPoint = Offset(180f, 320f)
        val outcome = resolveLongPressGestureOutcome(
            touchOffset = touchPoint,
            totalDragX = 4f,
            totalDragY = -3f,
            swipeAlreadyTriggered = false,
            tabIds = listOf("tab-1", "tab-2"),
            activeTabId = "tab-1",
            dragSlopPx = 24f,
            swipeThresholdPx = 36f
        )
        assertTrue(outcome is LongPressGestureOutcome.OpenContextMenu)
        assertEquals(touchPoint, (outcome as LongPressGestureOutcome.OpenContextMenu).touchOffset)
    }

    @Test
    fun phase14_horizontalDragAfterLongPress_switchesTabWithoutOpeningContextMenu() {
        val outcome = resolveLongPressGestureOutcome(
            touchOffset = Offset(200f, 300f),
            totalDragX = -52f,
            totalDragY = 2f,
            swipeAlreadyTriggered = false,
            tabIds = listOf("tab-1", "tab-2"),
            activeTabId = "tab-1",
            dragSlopPx = 24f,
            swipeThresholdPx = 36f
        )
        assertTrue(outcome is LongPressGestureOutcome.HoldSwipe)

        // Even when swipeAlreadyTriggered is true, it never returns OpenContextMenu
        val afterHandled = resolveLongPressGestureOutcome(
            touchOffset = Offset(200f, 300f),
            totalDragX = -52f,
            totalDragY = 2f,
            swipeAlreadyTriggered = true,
            tabIds = listOf("tab-1", "tab-2"),
            activeTabId = "tab-1"
        )
        assertFalse(afterHandled is LongPressGestureOutcome.OpenContextMenu)
    }

    @Test
    fun phase14_secretRedactor_masksBearerTokensApiKeysAndPemBlocks() {
        val rawOutput = """
            $ curl -H "Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.payload.sig" https://api.example.com
            export GITHUB_TOKEN=ghp_1234567890abcdefghijklmnopqrstuvwx
            export AWS_KEY=AKIAIOSFODNN7EXAMPLE
            OPENAI_KEY=sk-proj-abcdefghijklmnopqrstuvwxyz123456
            password=superSecretPass123
            -----BEGIN OPENSSH PRIVATE KEY-----
            b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAAAMwAAAAtzc2gtZW
            -----END OPENSSH PRIVATE KEY-----
        """.trimIndent()

        val redacted = SecretRedactor.redactSecrets(rawOutput)
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"))
        assertFalse(redacted.contains("ghp_1234567890abcdefghijklmnopqrstuvwx"))
        assertFalse(redacted.contains("AKIAIOSFODNN7EXAMPLE"))
        assertFalse(redacted.contains("sk-proj-abcdefghijklmnopqrstuvwxyz123456"))
        assertFalse(redacted.contains("superSecretPass123"))
        assertFalse(redacted.contains("b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAAAMwAAAAtzc2gtZW"))
        assertTrue(redacted.contains("Bearer [REDACTED]"))
        assertTrue(redacted.contains("[REDACTED_KEY]"))
        assertTrue(redacted.contains("password=[REDACTED]"))
        assertTrue(
            redacted.contains("-----BEGIN OPENSSH PRIVATE KEY-----\n[REDACTED]\n-----END OPENSSH PRIVATE KEY-----")
        )
    }

    @Test
    fun phase14_promptStripper_removesCommonShellPrompts() {
        val sample = """
            root@vps-prod:~# systemctl status nginx
            ● nginx.service - A high performance web server
            $ docker ps --format '{{.Names}}'
        """.trimIndent()
        val stripped = PromptStripper.stripLeadingPrompts(sample)
        assertEquals(
            "systemctl status nginx\n● nginx.service - A high performance web server\ndocker ps --format '{{.Names}}'",
            stripped
        )
    }

    // =========================================================================
    // Phase 15 Tests: Unified Gesture Routing & Wide-Char-Safe Selection
    // =========================================================================

    @Test
    fun phase15_gestureController_routesTapToSgrMouseWhenMouseTrackingActive() {
        // Normal mode: tap focuses IME
        val normalAction = TerminalGestureController.routeTap(
            col1Based = 10,
            row1Based = 5,
            mouseTrackingMode = 0,
            sgrMouseMode = false
        )
        assertEquals(GestureAction.FocusAndKeyboard, normalAction)

        // Mouse tracking mode 1000 + SGR 1006
        val mouseAction = TerminalGestureController.routeTap(
            col1Based = 12,
            row1Based = 7,
            mouseTrackingMode = 1000,
            sgrMouseMode = true
        )
        assertTrue(mouseAction is GestureAction.SendMouseSequence)
        assertEquals("\u001b[<0;12;7M\u001b[<0;12;7m", (mouseAction as GestureAction.SendMouseSequence).sequence)
    }

    @Test
    fun phase15_gestureController_twoFingerScrollBypassesMouseModeToScrollLocalScrollback() {
        // Single-finger scroll in mouse mode 1002 + SGR 1006 sends SGR wheel event (64 = wheel up)
        val oneFinger = TerminalGestureController.routeVerticalPan(
            pointerCount = 1,
            rowsDelta = 2,
            col1Based = 15,
            row1Based = 8,
            mouseTrackingMode = 1002,
            sgrMouseMode = true
        )
        assertTrue(oneFinger is GestureAction.SendMouseSequence)
        assertEquals(
            "\u001b[<64;15;8M\u001b[<64;15;8M",
            (oneFinger as GestureAction.SendMouseSequence).sequence
        )

        // Two-finger scroll bypasses mouse reporting to scroll local scrollback
        val twoFinger = TerminalGestureController.routeVerticalPan(
            pointerCount = 2,
            rowsDelta = 3,
            col1Based = 15,
            row1Based = 8,
            mouseTrackingMode = 1002,
            sgrMouseMode = true
        )
        assertEquals(GestureAction.LocalScrollbackPan(3), twoFinger)
    }

    @Test
    fun phase15_selectionController_selectsWordsAndWideCharRowsSafely() {
        val buffer = TerminalBuffer(cols = 40, rows = 10)
        val parser = AnsiParser(buffer, RainglowThemes.Aztec)
        parser.processString("deploy /var/log/nginx/error.log 🚀done\r\n")

        // Double-tap on "/var/log/nginx/error.log" (col 10) selects entire path token
        val wordSel = TerminalSelectionController.selectWordAt(buffer, screenRow = 0, col = 10)
        val wordText = TerminalSelectionController.extractSelectedText(buffer, wordSel)
        assertEquals("/var/log/nginx/error.log", wordText)

        // Triple-tap selects entire non-blank line including wide emoji without splitting
        val lineSel = TerminalSelectionController.selectLineAt(buffer, screenRow = 0)
        val lineText = TerminalSelectionController.extractSelectedText(buffer, lineSel)
        assertEquals("deploy /var/log/nginx/error.log 🚀done", lineText)
    }

    // =========================================================================
    // Phase 16 Tests: Latch/Lock Modifier State Machine & Hardware Key Mapping
    // =========================================================================

    @Test
    fun phase16_modifierStateMachine_singleTapLatchesAndAutoClearsOnKey() {
        val machine = ModifierStateMachine(doubleTapTimeoutMs = 350L)

        // Single tap latches Ctrl
        assertEquals(ModifierLatchState.LATCHED, machine.tapCtrl(nowMs = 1_000L))
        assertTrue(machine.isCtrlActive)

        // Consuming after one key clears LATCHED state automatically
        machine.consumeAfterKeyPress()
        assertEquals(ModifierLatchState.OFF, machine.ctrlState)
        assertFalse(machine.isCtrlActive)
    }

    @Test
    fun phase16_modifierStateMachine_doubleTapLocksAcrossMultipleKeysUntilTappedAgain() {
        val machine = ModifierStateMachine(doubleTapTimeoutMs = 350L)

        // First tap -> LATCHED
        assertEquals(ModifierLatchState.LATCHED, machine.tapCtrl(nowMs = 2_000L))
        // Second tap within 350ms -> LOCKED
        assertEquals(ModifierLatchState.LOCKED, machine.tapCtrl(nowMs = 2_180L))

        // Consuming across multiple keys keeps Ctrl LOCKED
        machine.consumeAfterKeyPress()
        assertEquals(ModifierLatchState.LOCKED, machine.ctrlState)
        machine.consumeAfterKeyPress()
        assertEquals(ModifierLatchState.LOCKED, machine.ctrlState)

        // Tapping again unlocks to OFF
        assertEquals(ModifierLatchState.OFF, machine.tapCtrl(nowMs = 3_500L))
        assertFalse(machine.isCtrlActive)
    }

    @Test
    fun phase16_hardwareKeyMapper_mapsShiftTabF1ToF12AndCtrlC() {
        // Shift+Tab -> \u001b[Z
        val shiftTab = HardwareKeyMapper.mapHardwareKeyToBytes(Key.Tab, ctrl = false, alt = false, shift = true)
        assertNotNull(shiftTab)
        assertEquals("\u001b[Z", String(shiftTab!!, Charsets.UTF_8))

        // F1 -> \u001bOP, F5 -> \u001b[15~, F12 -> \u001b[24~
        assertEquals(
            "\u001bOP",
            String(HardwareKeyMapper.mapHardwareKeyToBytes(Key.F1, false, false, false)!!, Charsets.UTF_8)
        )
        assertEquals(
            "\u001b[15~",
            String(HardwareKeyMapper.mapHardwareKeyToBytes(Key.F5, false, false, false)!!, Charsets.UTF_8)
        )
        assertEquals(
            "\u001b[24~",
            String(HardwareKeyMapper.mapHardwareKeyToBytes(Key.F12, false, false, false)!!, Charsets.UTF_8)
        )

        // Ctrl+C -> 0x03
        val ctrlC = HardwareKeyMapper.mapHardwareKeyToBytes(Key.C, ctrl = true, alt = false, shift = false)
        assertNotNull(ctrlC)
        assertArrayEquals(byteArrayOf(0x03), ctrlC)
    }

    @Test
    fun phase16_arrowKeys_keepTerminalAndKittyEncodingsAcrossInputPaths() {
        val arrows = mapOf(KittyProtocol.KEY_UP to 'A', KittyProtocol.KEY_DOWN to 'B', KittyProtocol.KEY_RIGHT to 'C', KittyProtocol.KEY_LEFT to 'D')
        for ((key, suffix) in arrows) {
            for (flags in 0..31) {
                val state = KittyProtocol.KeyboardState().apply { pushFlags(flags) }
                assertArrayEquals("\u001b[$suffix".toByteArray(), KittyProtocol.encodeKeyEvent(key, keyboardState = state))
                assertArrayEquals("\u001b[1;5$suffix".toByteArray(), KittyProtocol.encodeKeyEvent(key, ctrl = true, keyboardState = state))
                assertArrayEquals("\u001b[$suffix".toByteArray(), TerminalStdinFlow.encodeEventToBytes(StdinEvent.Key(key), state))
                state.applicationCursorKeys = true
                assertArrayEquals("\u001bO$suffix".toByteArray(), KittyProtocol.encodeKeyEvent(key, keyboardState = state))
                assertArrayEquals("\u001b[1;2$suffix".toByteArray(), KittyProtocol.encodeKeyEvent(key, shift = true, keyboardState = state))
            }
        }
        assertArrayEquals("\u001b[A".toByteArray(), TerminalStdinFlow.encodeEventToBytes(StdinEvent.Key(KittyProtocol.KEY_UP)))
        assertEquals(KittyProtocol.KEY_UP, HardwareKeyMapper.mapComposeKeyToKittyKey(Key.DirectionUp))
        assertArrayEquals(
            "\u001b[1;5B".toByteArray(),
            HardwareKeyMapper.encodeHardwareKey(kittyKeyCode = KittyProtocol.KEY_DOWN, ctrl = true)!!
        )
    }

    @Test
    fun phase16_arrowEventsRespectNegotiatedReporting() {
        for (flags in 0..31) {
            val state = KittyProtocol.KeyboardState().apply { pushFlags(flags) }
            val reportsEvents = state.isFlagSet(KittyProtocol.FLAG_REPORT_EVENT_TYPES)
            for (event in listOf(KittyProtocol.EVENT_KEY_REPEAT, KittyProtocol.EVENT_KEY_RELEASE)) {
                val expected = when {
                    reportsEvents -> "\u001b[1;1:${event}C"
                    event == KittyProtocol.EVENT_KEY_RELEASE -> ""
                    else -> "\u001b[C"
                }
                assertArrayEquals(expected.toByteArray(), KittyProtocol.encodeKeyEvent(KittyProtocol.KEY_RIGHT, eventType = event, keyboardState = state))
            }
        }
    }

    @Test
    fun phase16_trackpadAccumulatorAndBracketedPasteHelper() {
        val acc = TrackpadCursorAccumulator(stepPx = 10f)
        assertEquals(listOf(KittyProtocol.KEY_RIGHT, KittyProtocol.KEY_RIGHT), acc.onDragDelta(24f, 0f))
        assertEquals(listOf(KittyProtocol.KEY_UP), acc.onDragDelta(0f, -15f))

        // Bracketed paste wraps payload when mode 2004 is enabled
        val wrapped = String(
            TerminalPasteHelper.formatPastePayload("echo hi\necho bye", bracketedPasteEnabled = true),
            Charsets.UTF_8
        )
        assertEquals("\u001b[200~echo hi\necho bye\u001b[201~", wrapped)
        assertFalse(TerminalPasteHelper.requiresMultilineWarning("echo hi\necho bye", bracketedPasteEnabled = true))
        assertTrue(TerminalPasteHelper.requiresMultilineWarning("echo hi\necho bye", bracketedPasteEnabled = false))
    }

    // =========================================================================
    // Phase 17 Tests: Auto-Reconnect Backoff & Clean Exit-Status / Signal Banners
    // =========================================================================

    @Test
    fun phase17_reconnectController_calculatesExponentialBackoffAndNetworkTransitions() {
        val controller = SshReconnectController(
            baseDelayMs = 1_000L,
            maxDelayMs = 30_000L,
            jitterProvider = { 0L } // deterministic for schedule testing
        )

        // Exponential schedule: 1s, 2s, 4s, 8s, 16s, capped at 30s
        assertEquals(1_000L, controller.computeBackoffDelayMs(1, includeJitter = false))
        assertEquals(2_000L, controller.computeBackoffDelayMs(2, includeJitter = false))
        assertEquals(4_000L, controller.computeBackoffDelayMs(3, includeJitter = false))
        assertEquals(8_000L, controller.computeBackoffDelayMs(4, includeJitter = false))
        assertEquals(16_000L, controller.computeBackoffDelayMs(5, includeJitter = false))
        assertEquals(30_000L, controller.computeBackoffDelayMs(6, includeJitter = false))

        controller.onConnected()
        assertEquals(ReconnectPhase.CONNECTED, controller.snapshot.phase)

        // Unexpected disconnect transitions to SCHEDULED_RETRY (Attempt #1, 1000ms)
        val retry1 = controller.onUnexpectedDisconnect("Socket timeout", includeJitter = false)
        assertEquals(ReconnectPhase.SCHEDULED_RETRY, retry1.phase)
        assertEquals(1, retry1.attempt)
        assertEquals(1_000L, retry1.nextRetryDelayMs)

        // Network loss transitions to WAITING_FOR_NETWORK
        controller.onNetworkLost()
        assertEquals(ReconnectPhase.WAITING_FOR_NETWORK, controller.snapshot.phase)

        // Network recovery transitions immediately back to SCHEDULED_RETRY
        val restored = controller.onNetworkRestored(includeJitter = false)
        assertEquals(ReconnectPhase.SCHEDULED_RETRY, restored.phase)
        assertEquals(1, restored.attempt)

        // Auto-resume command resolution
        assertEquals(
            "cd '/srv/app' && tmux attach -t deploy\r",
            SshReconnectController.resolveAutoResumeCommand(
                osc88Command = "tmux attach -t deploy",
                osc88Cwd = "/srv/app"
            )
        )
        assertNull(SshReconnectController.resolveAutoResumeCommand(null, null, null))
    }

    @Test
    fun phase17_exitBannerFormatter_formatsCleanCodesSignalsAndClearsOsc7501Tasks() {
        assertEquals("[Process exited with code 0]", SshExitBannerFormatter.formatExitBanner(0, null))
        assertEquals("[Process exited with code 1]", SshExitBannerFormatter.formatExitBanner(1, null))
        assertEquals("[Process exited with code 137 (SIGKILL)]", SshExitBannerFormatter.formatExitBanner(null, "KILL"))
        assertEquals("[Process exited with code 143 (SIGTERM)]", SshExitBannerFormatter.formatExitBanner(null, "TERM"))
        assertEquals("[Process exited with code 137 (SIGKILL)]", SshExitBannerFormatter.formatExitBanner(137, null))
        assertEquals("[Connection closed by remote host]", SshExitBannerFormatter.formatExitBanner(null, null))

        // Verify applyChannelExitToTerminal writes banner and clears active OSC 7501 working/blocked tasks
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        val parser = AnsiParser(buffer, RainglowThemes.Aztec)
        parser.processString("\u001b]7501;state=working:id=build:app=docker\u0007")
        assertEquals(1, buffer.oscState.snapshot.value.tasks7501.size)

        val banner = SshExitBannerFormatter.applyChannelExitToTerminal(
            buffer = buffer,
            parser = parser,
            exitStatus = null,
            exitSignal = "KILL"
        )
        assertEquals("[Process exited with code 137 (SIGKILL)]", banner)
        assertTrue(buffer.oscState.snapshot.value.tasks7501.isEmpty())

        val extracted = TerminalTextExtractor.extractText(buffer, ExtractionScope.VisibleScreen)
        assertTrue(extracted.contains("[Process exited with code 137 (SIGKILL)]"))
    }
}

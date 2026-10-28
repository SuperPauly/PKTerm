package com.example.ui.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalGestureAndCopyTest {

    // ==========================================
    // Phase 14: Long-Press & Secret Redaction
    // ==========================================

    @Test
    fun testStationaryLongPressReleaseOpensMenu() {
        val helper = LongPressGestureStateHelper(slopThresholdPx = 36f)
        assertEquals(LongPressGestureStateHelper.State.IDLE, helper.state)

        // 1. Long-press recognized at (150, 300)
        helper.onLongPress(150f, 300f)
        assertEquals(LongPressGestureStateHelper.State.LONG_PRESSED_STATIONARY, helper.state)

        // 2. Small sub-threshold movement (jitter / stationary hold)
        val dragExceeded = helper.onDrag(8f, 4f)
        assertFalse(dragExceeded)
        assertEquals(LongPressGestureStateHelper.State.LONG_PRESSED_STATIONARY, helper.state)

        // 3. Finger lifts -> triggers context menu
        val result = helper.onRelease()
        assertTrue(result is LongPressGestureStateHelper.ReleaseResult.OpenContextMenu)
        val menuResult = result as LongPressGestureStateHelper.ReleaseResult.OpenContextMenu
        assertEquals(150f, menuResult.touchX, 0.01f)
        assertEquals(300f, menuResult.touchY, 0.01f)
        assertEquals(LongPressGestureStateHelper.State.IDLE, helper.state)
    }

    @Test
    fun testLongPressHorizontalDragExceedingSlopTransitionsToSwipe() {
        val helper = LongPressGestureStateHelper(slopThresholdPx = 36f)

        // 1. Long-press recognized
        helper.onLongPress(100f, 250f)

        // 2. Dragging horizontally across slop threshold
        val drag1 = helper.onDrag(20f, 0f)
        assertFalse(drag1)
        assertEquals(LongPressGestureStateHelper.State.LONG_PRESSED_STATIONARY, helper.state)

        val drag2 = helper.onDrag(25f, 0f) // total accumulated = 45f >= 36f
        assertTrue(drag2)
        assertEquals(LongPressGestureStateHelper.State.HORIZONTAL_DRAG_ACTIVE, helper.state)

        // 3. Releasing after horizontal swipe should NOT open context menu
        val result = helper.onRelease()
        assertTrue(result is LongPressGestureStateHelper.ReleaseResult.None)
        assertEquals(LongPressGestureStateHelper.State.IDLE, helper.state)
    }

    @Test
    fun testSecretRedactorMasksBearerTokens() {
        val raw = "GET /api/v1/user HTTP/1.1\nAuthorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.payload.sig\nHost: example.com"
        val redacted = SecretRedactor.redact(raw)

        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"))
        assertTrue(redacted.contains("Authorization: Bearer [REDACTED]"))
        assertTrue(redacted.contains("Host: example.com"))
    }

    @Test
    fun testSecretRedactorMasksAwsAndGenericApiKeys() {
        val raw = "Connecting: AWS_KEY=AKIAIOSFODNN7EXAMPLE api_key=\"sec_live_9876543210abcdef\" password='SuperSecretPassword123' done"
        val redacted = SecretRedactor.redact(raw)

        assertFalse(redacted.contains("AKIAIOSFODNN7EXAMPLE"))
        assertFalse(redacted.contains("sec_live_9876543210abcdef"))
        assertFalse(redacted.contains("SuperSecretPassword123"))

        assertTrue(redacted.contains("AKIA[REDACTED]"))
        assertTrue(redacted.contains("api_key=\"[REDACTED]\""))
        assertTrue(redacted.contains("password='[REDACTED]'"))
    }

    @Test
    fun testSecretRedactorMasksPemPrivateKeys() {
        val raw = """
            Connecting to remote host...
            -----BEGIN RSA PRIVATE KEY-----
            MIIEowIBAAKCAQEA0Y1234567890abcdefghijklmnopqrstuvwxyz
            abcdefghijklmnopqrstuvwxyz0123456789+/==
            -----END RSA PRIVATE KEY-----
            Connection established successfully.
        """.trimIndent()

        val redacted = SecretRedactor.redact(raw)
        assertFalse(redacted.contains("MIIEowIBAAKCAQEA0Y1234567890abcdef"))
        assertTrue(redacted.contains("-----BEGIN PRIVATE KEY-----\n[REDACTED]\n-----END PRIVATE KEY-----"))
        assertTrue(redacted.contains("Connection established successfully."))
    }

    // ==========================================
    // Phase 15: Touch Mouse & Word/Line Selection
    // ==========================================

    @Test
    fun testMouseReporterNormalVsSgrEncoding() {
        // Mode 1000/1006 SGR Click
        val sgrClick = TerminalMouseReporter.encodeClick(
            button = TerminalMouseReporter.BUTTON_LEFT,
            col = 24,
            row = 12,
            sgrMode = true
        )
        assertEquals("\u001b[<0;24;12M\u001b[<0;24;12m", sgrClick)

        // Mode 1002/1006 SGR Drag motion (button + 32 = 32)
        val sgrDrag = TerminalMouseReporter.encodeMotion(
            button = TerminalMouseReporter.BUTTON_LEFT,
            col = 26,
            row = 14,
            sgrMode = true
        )
        assertEquals("\u001b[<32;26;14M", sgrDrag)

        // SGR Mouse Wheel
        val sgrWheelUp = TerminalMouseReporter.encodeWheel(isScrollUp = true, col = 10, row = 5, sgrMode = true)
        val sgrWheelDown = TerminalMouseReporter.encodeWheel(isScrollUp = false, col = 10, row = 5, sgrMode = true)
        assertEquals("\u001b[<64;10;5M", sgrWheelUp)
        assertEquals("\u001b[<65;10;5M", sgrWheelDown)

        // Normal X10 Click (non-SGR)
        val x10Click = TerminalMouseReporter.encodeClick(
            button = TerminalMouseReporter.BUTTON_LEFT,
            col = 5,
            row = 10,
            sgrMode = false
        )
        // button 0 + 32 = ' ', col 5 + 32 = '%', row 10 + 32 = '*'
        // release button 3 + 32 = '#'
        val expectedPress = "\u001b[M %*"
        val expectedRelease = "\u001b[M#%*"
        assertEquals(expectedPress + expectedRelease, x10Click)
    }

    @Test
    fun testWordAndLineBoundarySelectionOnNormalText() {
        val rowText = "git commit -m \"initial release\""

        // Double-tap on "commit" at col 5 ('o')
        val commitBoundary = TerminalSelectionHelper.findWordBoundary(rowText, col = 5)
        assertEquals(4..9, commitBoundary)
        assertEquals("commit", rowText.substring(commitBoundary.first, commitBoundary.last + 1))

        // Double-tap on "-m" at col 11
        val mBoundary = TerminalSelectionHelper.findWordBoundary(rowText, col = 11)
        assertEquals(11..12, mBoundary)
        assertEquals("-m", rowText.substring(mBoundary.first, mBoundary.last + 1))

        // Triple-tap: line boundary (trimming trailing padding)
        val lineBoundary = TerminalSelectionHelper.findLineBoundary(rowText)
        assertEquals(0..30, lineBoundary)
        assertEquals(rowText, rowText.substring(lineBoundary.first, lineBoundary.last + 1))
    }

    @Test
    fun testWordAndLineBoundarySelectionOnWideCharacters() {
        // String with ASCII + CJK characters
        // In terminal rows, wide characters occupy 2 columns: lead char at col N, spacer at col N+1
        val rowText = "cd /home/世界/docs"
        // Let's mark col 10 ('\u0000') as wide spacer for '世' at 9, and col 12 as wide spacer for '界' at 11
        val isWideSpacer: (Int) -> Boolean = { col -> col == 10 || col == 12 }

        // Double-tap on the spacer col 10 of '世'
        val boundaryFromSpacer = TerminalSelectionHelper.findWordBoundary(
            rowText = rowText,
            col = 10,
            isWideSpacer = isWideSpacer
        )
        // Word boundary should start at 0 (or path component boundary) and encompass wide character pair
        assertTrue(boundaryFromSpacer.contains(9))
        assertTrue(boundaryFromSpacer.contains(10))

        // Line boundary on trailing whitespace
        val paddedRow = "echo hello    "
        val trimmedLine = TerminalSelectionHelper.findLineBoundary(paddedRow)
        assertEquals(0..9, trimmedLine)
        assertEquals("echo hello", paddedRow.substring(trimmedLine.first, trimmedLine.last + 1))
    }
}

package com.example.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalGestureCoreTest {
    @Test
    fun `wheel routing caps reports and gives two fingers local scrollback`() {
        val wheel = GestureAction.SendMouseSequence("\u001b[<64;2;3M".repeat(10))
        assertEquals(wheel, TerminalGestureCore.routeVerticalPan(1, 11, 2, 3, 1003))
        assertEquals(GestureAction.LocalScrollbackPan(11), TerminalGestureCore.routeVerticalPan(2, 11, 2, 3, 1003))
    }

    @Test
    fun `release opens context menu only within slop and before routing a swipe`() {
        assertTrue(LongPressCore.opensContextMenu(23f, -23f, false))
        assertFalse(LongPressCore.opensContextMenu(0f, 24f, false))
        assertFalse(LongPressCore.opensContextMenu(0f, 0f, true))
    }

    @Test
    fun `legacy mouse coordinates are bounded while SGR coordinates are not`() {
        assertEquals("\u001b[M !\u00ff", MouseEncoder.encodeNormalMouseEvent(0, 0, 900))
        assertEquals("\u001b[<0;1;900m", MouseEncoder.encodeSgrMouseEvent(0, 0, 900, pressed = false))
    }
}

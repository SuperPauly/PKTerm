package com.example.feature.terminal

import androidx.compose.ui.input.key.Key
import com.example.core.terminal.HoldSwipeDestination
import com.example.kitty.KittyProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalKeyMappingTest {
    @Test
    fun `enter and numpad enter map to kitty enter`() {
        assertEquals(KittyProtocol.KEY_ENTER, kittyKeyFor(Key.Enter))
        assertEquals(KittyProtocol.KEY_ENTER, kittyKeyFor(Key.NumPadEnter))
    }

    @Test
    fun `navigation keys map to kitty codes`() {
        assertEquals(KittyProtocol.KEY_UP, kittyKeyFor(Key.DirectionUp))
        assertEquals(KittyProtocol.KEY_PAGE_DOWN, kittyKeyFor(Key.PageDown))
        assertEquals(KittyProtocol.KEY_INSERT, kittyKeyFor(Key.Insert))
    }

    @Test
    fun `printable keys are not kitty mapped`() {
        assertNull(kittyKeyFor(Key.A))
    }

    @Test
    fun `hold swipe to a tab switches to that tab only`() {
        val calls = mutableListOf<String>()
        val actions = TerminalHoldActions(
            onOpenContextMenu = { calls += "ctx" },
            onSwitchTab = { calls += "tab:$it" },
            onOpenMenu = { calls += "menu" },
            onOpenSettings = { calls += "settings" },
        )
        actions.dispatch(HoldSwipeDestination.SwitchToTab("t2"))
        actions.dispatch(HoldSwipeDestination.OpenMainMenu)
        actions.dispatch(HoldSwipeDestination.OpenOptionsSettings)
        actions.dispatch(HoldSwipeDestination.None)
        assertEquals(listOf("tab:t2", "menu", "settings"), calls)
    }
}

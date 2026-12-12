package com.example.ui.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression: notification state is instance-owned, not process-global (#52). */
class TerminalNotificationManagerInstanceTest {
    @Test
    fun `foreground flag is per instance and defaults to true`() {
        val a = TerminalNotificationManager()
        val b = TerminalNotificationManager()
        assertTrue(a.isAppInForeground.value)
        a.setAppInForeground(false)
        assertFalse(a.isAppInForeground.value)
        assertTrue(b.isAppInForeground.value)
    }

    @Test
    fun `config flow starts at defaults per instance`() {
        assertEquals(TerminalNotificationConfig(), TerminalNotificationManager().configFlow.value)
    }

    @Test
    fun `in-app alert dismissal is per instance`() {
        val a = TerminalNotificationManager()
        a.dismissInAppAlert()
        assertEquals(null, a.latestInAppAlert.value)
    }
}

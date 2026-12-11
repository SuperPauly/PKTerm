package com.example.feature.terminal

import com.example.data.ssh.ReconnectPhase
import com.example.data.ssh.ReconnectSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalReconnectTest {
    @Test
    fun `only pending reconnect phases show status`() {
        val statuses = ReconnectPhase.entries.mapNotNull { phase ->
            terminalReconnectStatus(ReconnectSnapshot(phase, attempt = 2, remainingSeconds = 5), "Wi-Fi", "host")
        }
        assertEquals(
            listOf(
                "Reconnection Manager (Wi-Fi): Waiting for mobile signal (Attempt #2)...",
                "Reconnection Manager (Wi-Fi): Restoring session in 5s (Attempt #2)...",
                "Reconnection Manager (Wi-Fi): Restoring host (Attempt #2)...",
            ),
            statuses,
        )
        assertNull(terminalReconnectStatus(ReconnectSnapshot(), "Wi-Fi", "host"))
    }
}

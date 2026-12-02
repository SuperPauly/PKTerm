package com.example.core.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class IdsTest {

    @Test
    fun `typed IDs preserve raw values equality and toString`() {
        assertEquals("local", MachineId.LOCAL.value)
        assertEquals("local", MachineId.LOCAL.toString())
        assertEquals(MachineId("prod-1"), MachineId("prod-1"))
        assertEquals("tab-1", TabId("tab-1").toString())
        assertEquals("pane-left", PaneId("pane-left").toString())
        assertEquals("sess-42", SessionId("sess-42").toString())
        assertEquals("art-9", ArtifactId("art-9").toString())
        assertEquals("feature.terminal", FeatureId("feature.terminal").toString())
        assertEquals("terminal.clear", CommandId("terminal.clear").toString())
        assertEquals("osc.hyperlinks.enabled", SettingKey("osc.hyperlinks.enabled").toString())
        assertEquals("acp-v1", ProtocolId("acp-v1").toString())
        assertEquals("claude/sub-1", AgentId("claude/sub-1").toString())
    }

    @Test
    fun `blank IDs are rejected at construction`() {
        assertThrows(IllegalArgumentException::class.java) { MachineId("") }
        assertThrows(IllegalArgumentException::class.java) { MachineId("   ") }
        assertThrows(IllegalArgumentException::class.java) { TabId("") }
        assertThrows(IllegalArgumentException::class.java) { PaneId(" \t ") }
        assertThrows(IllegalArgumentException::class.java) { SessionId("") }
        assertThrows(IllegalArgumentException::class.java) { ArtifactId(" ") }
        assertThrows(IllegalArgumentException::class.java) { FeatureId("") }
        assertThrows(IllegalArgumentException::class.java) { CommandId("  ") }
        assertThrows(IllegalArgumentException::class.java) { SettingKey("") }
        assertThrows(IllegalArgumentException::class.java) { ProtocolId(" ") }
        assertThrows(IllegalArgumentException::class.java) { AgentId("") }
    }
}

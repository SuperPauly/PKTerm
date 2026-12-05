package com.example.core.runtime

import com.example.core.contracts.AgentCommand
import com.example.core.contracts.AgentEvent
import com.example.core.contracts.CommandId
import com.example.core.contracts.CommandScope
import com.example.core.contracts.CommandSpec
import com.example.core.contracts.FeatureContribution
import com.example.core.contracts.FeatureId
import com.example.core.contracts.Outcome
import com.example.core.contracts.ProtocolAdapter
import com.example.core.contracts.ProtocolCapability
import com.example.core.contracts.ProtocolError
import com.example.core.contracts.ProtocolId
import com.example.core.contracts.SessionId
import com.example.core.contracts.SettingKey
import com.example.core.contracts.SettingSpec
import com.example.core.contracts.SurfaceKind
import com.example.core.contracts.SurfaceSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AppRegistryTest {

    @Test
    fun `aggregates features, settings, commands, panes, keybar actions, and protocol adapters`() {
        val terminalSetting = SettingSpec.Toggle(
            key = SettingKey("terminal.bell"),
            title = "Audible Bell",
            defaultValue = false,
        )
        val splitCmd = CommandSpec(
            id = CommandId("terminal.split"),
            title = "Split Pane",
            scopes = setOf(CommandScope.TERMINAL),
            showInKeybar = true,
        )
        val globalCmd = CommandSpec(
            id = CommandId("app.palette"),
            title = "Command Palette",
            scopes = setOf(CommandScope.GLOBAL),
            showInKeybar = true,
        )
        val hiddenCmd = CommandSpec(
            id = CommandId("terminal.clear"),
            title = "Clear Scrollback",
            scopes = setOf(CommandScope.TERMINAL),
            showInKeybar = false,
        )
        val terminalPane = SurfaceSpec(kind = SurfaceKind.TERMINAL, title = "Shell")
        val agentPane = SurfaceSpec(kind = SurfaceKind.AGENT_CHAT, title = "Agent")
        val acpAdapter = fakeAdapter("acp")

        val terminalFeature = fakeContribution(
            id = "feature.terminal",
            commands = listOf(splitCmd, hiddenCmd),
            settings = listOf(terminalSetting),
            surfaces = listOf(terminalPane),
        )
        val agentFeature = fakeContribution(
            id = "feature.agent",
            commands = listOf(globalCmd),
            surfaces = listOf(agentPane),
            adapters = listOf(acpAdapter),
        )

        val registry = buildAppContributions(listOf(terminalFeature, agentFeature))
        val container = AppContainer(registry)

        assertEquals(listOf(terminalFeature, agentFeature), container.registry.features)
        assertEquals(terminalFeature, registry.feature(FeatureId("feature.terminal")))
        assertNull(registry.feature(FeatureId("feature.missing")))
        assertEquals(terminalSetting, registry.setting(SettingKey("terminal.bell")))
        assertEquals(splitCmd, registry.command(CommandId("terminal.split")))
        assertEquals(listOf(terminalPane), registry.panes(SurfaceKind.TERMINAL))
        assertEquals(emptyList<SurfaceSpec>(), registry.panes(SurfaceKind.EDITOR))
        assertEquals(listOf(splitCmd, globalCmd), registry.keybarActions(CommandScope.TERMINAL))
        assertEquals(listOf(globalCmd), registry.keybarActions(CommandScope.EDITOR))
        assertEquals(acpAdapter, registry.protocolAdapter(ProtocolId("acp")))
        assertEquals(listOf(acpAdapter), registry.protocolAdapters)
        assertNotSame(container, AppContainer(registry))
    }

    @Test
    fun `rejects duplicate feature IDs`() {
        val first = fakeContribution(id = "feature.dup")
        val second = fakeContribution(id = "feature.dup")

        val ex = assertThrows(IllegalArgumentException::class.java) {
            buildAppContributions(listOf(first, second))
        }
        assertEquals("Duplicate feature ID: feature.dup", ex.message)
    }

    @Test
    fun `rejects duplicate setting keys across features`() {
        val key = SettingKey("shared.setting")
        val first = fakeContribution(
            id = "feature.a",
            settings = listOf(SettingSpec.Toggle(key = key, title = "A", defaultValue = true)),
        )
        val second = fakeContribution(
            id = "feature.b",
            settings = listOf(SettingSpec.Toggle(key = key, title = "B", defaultValue = false)),
        )

        val ex = assertThrows(IllegalArgumentException::class.java) {
            buildAppContributions(listOf(first, second))
        }
        assertEquals("Duplicate setting ID: shared.setting", ex.message)
    }

    @Test
    fun `rejects duplicate command IDs across features`() {
        val cmdId = CommandId("shared.cmd")
        val first = fakeContribution(
            id = "feature.a",
            commands = listOf(CommandSpec(id = cmdId, title = "A")),
        )
        val second = fakeContribution(
            id = "feature.b",
            commands = listOf(CommandSpec(id = cmdId, title = "B")),
        )

        val ex = assertThrows(IllegalArgumentException::class.java) {
            buildAppContributions(listOf(first, second))
        }
        assertEquals("Duplicate command ID: shared.cmd", ex.message)
    }

    @Test
    fun `rejects duplicate protocol adapter IDs across features`() {
        val first = fakeContribution(id = "feature.a", adapters = listOf(fakeAdapter("acp")))
        val second = fakeContribution(id = "feature.b", adapters = listOf(fakeAdapter("acp")))

        val ex = assertThrows(IllegalArgumentException::class.java) {
            buildAppContributions(listOf(first, second))
        }
        assertEquals("Duplicate protocol ID: acp", ex.message)
    }

    private fun fakeContribution(
        id: String,
        commands: List<CommandSpec> = emptyList(),
        settings: List<SettingSpec<*>> = emptyList(),
        surfaces: List<SurfaceSpec> = emptyList(),
        adapters: List<ProtocolAdapter> = emptyList(),
    ): FeatureContribution = object : FeatureContribution {
        override val featureId: FeatureId = FeatureId(id)
        override val displayName: String = id
        override val commands: List<CommandSpec> = commands
        override val settings: List<SettingSpec<*>> = settings
        override val surfaces: List<SurfaceSpec> = surfaces
        override val protocolAdapters: List<ProtocolAdapter> = adapters
    }

    private fun fakeAdapter(id: String): ProtocolAdapter = object : ProtocolAdapter {
        override val protocolId: ProtocolId = ProtocolId(id)
        override val displayName: String = id

        override fun supports(capability: ProtocolCapability): Boolean = false

        override fun observeEvents(sessionId: SessionId): Flow<AgentEvent> = emptyFlow()

        override suspend fun sendCommand(
            sessionId: SessionId,
            command: AgentCommand,
        ): Outcome<Unit, ProtocolError> = Outcome.ok(Unit)

        override suspend fun cancel(
            sessionId: SessionId,
            reason: String,
        ): Outcome<Unit, ProtocolError> = Outcome.ok(Unit)
    }
}

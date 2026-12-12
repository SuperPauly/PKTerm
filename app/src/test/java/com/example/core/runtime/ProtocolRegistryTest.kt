package com.example.core.runtime

import com.example.core.contracts.AcpClientPort
import com.example.core.contracts.AgentCommand
import com.example.core.contracts.AgentEvent
import com.example.core.contracts.ExecRequest
import com.example.core.contracts.FeatureContribution
import com.example.core.contracts.FeatureId
import com.example.core.contracts.Outcome
import com.example.core.contracts.ProtocolAdapter
import com.example.core.contracts.ProtocolCapability
import com.example.core.contracts.ProtocolError
import com.example.core.contracts.ProtocolId
import com.example.core.contracts.SessionId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ProtocolRegistryTest {
    private val plain = FakeAdapter("osc", setOf(ProtocolCapability.STREAMING_TEXT))
    private val acp = FakeAcp("acp", setOf(ProtocolCapability.STREAMING_TEXT, ProtocolCapability.CANCELLATION))
    private val registry = ProtocolRegistry(
        buildAppContributions(listOf(Contribution("a", plain), Contribution("b", acp))),
    )

    @Test
    fun looksUpAdaptersById() {
        assertSame(plain, registry.adapter(ProtocolId("osc")))
        assertNull(registry.adapter(ProtocolId("missing")))
        assertEquals(listOf<ProtocolAdapter>(plain, acp), registry.adapters)
    }

    @Test
    fun acpReturnsOnlyAcpClients() {
        assertNotNull(registry.acp(ProtocolId("acp")))
        assertNull(registry.acp(ProtocolId("osc")))
        assertNull(registry.acp(ProtocolId("missing")))
    }

    @Test
    fun supportingFiltersByCapability() {
        assertEquals(listOf<ProtocolAdapter>(acp), registry.supporting(ProtocolCapability.CANCELLATION))
        assertEquals(2, registry.supporting(ProtocolCapability.STREAMING_TEXT).size)
        assertEquals(emptyList<ProtocolAdapter>(), registry.supporting(ProtocolCapability.DIFFS))
    }

    private class Contribution(id: String, adapter: ProtocolAdapter) : FeatureContribution {
        override val featureId = FeatureId(id)
        override val displayName = id
        override val protocolAdapters = listOf(adapter)
    }

    private open class FakeAdapter(id: String, private val capabilities: Set<ProtocolCapability>) : ProtocolAdapter {
        override val protocolId = ProtocolId(id)
        override val displayName = id

        override fun supports(capability: ProtocolCapability) = capability in capabilities

        override fun observeEvents(sessionId: SessionId): Flow<AgentEvent> = emptyFlow()

        override suspend fun sendCommand(sessionId: SessionId, command: AgentCommand): Outcome<Unit, ProtocolError> =
            Outcome.ok(Unit)

        override suspend fun cancel(sessionId: SessionId, reason: String): Outcome<Unit, ProtocolError> =
            Outcome.ok(Unit)
    }

    private class FakeAcp(id: String, capabilities: Set<ProtocolCapability>) :
        FakeAdapter(id, capabilities),
        AcpClientPort {
        override suspend fun open(sessionId: SessionId, request: ExecRequest): Outcome<Unit, ProtocolError> =
            Outcome.ok(Unit)

        override suspend fun close(sessionId: SessionId): Outcome<Unit, ProtocolError> = Outcome.ok(Unit)
    }
}

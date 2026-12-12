package com.example.core.runtime

import com.example.core.contracts.AcpClientPort
import com.example.core.contracts.AgentCommand
import com.example.core.contracts.AgentEvent
import com.example.core.contracts.AgentId
import com.example.core.contracts.ExecRequest
import com.example.core.contracts.ExecStream
import com.example.core.contracts.ExecStreamOpener
import com.example.core.contracts.Outcome
import com.example.core.contracts.ProtocolCapability
import com.example.core.contracts.ProtocolError
import com.example.core.contracts.ProtocolId
import com.example.core.contracts.SessionId
import com.example.core.contracts.TransportError
import com.example.core.contracts.flatMap
import com.example.core.contracts.mapError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * ACP client over any [ExecStreamOpener] (local Alpine stdio or SSH `ChannelExec`, never a PTY).
 * Collect [observeEvents] before [open]: events emitted with no collector are dropped.
 */
class AcpClient(
    private val opener: ExecStreamOpener,
    private val scope: CoroutineScope,
    private val agentId: AgentId,
    override val protocolId: ProtocolId = ProtocolId("acp"),
    override val displayName: String = "Agent Client Protocol",
    private val clock: () -> Long = System::currentTimeMillis,
) : AcpClientPort {
    private val sessions = ConcurrentHashMap<SessionId, AcpSession>()
    private val flows = ConcurrentHashMap<SessionId, MutableSharedFlow<AgentEvent>>()

    override fun supports(capability: ProtocolCapability): Boolean = capability in SUPPORTED

    override fun observeEvents(sessionId: SessionId): Flow<AgentEvent> = flowFor(sessionId).asSharedFlow()

    override suspend fun open(sessionId: SessionId, request: ExecRequest): Outcome<Unit, ProtocolError> {
        close(sessionId)
        if (request.allocatePty) {
            return Outcome.err(
                ProtocolError.TransportFailure(TransportError.IoFailure("ACP requires a non-PTY exec stream")),
            )
        }
        return opener.openExecStream(request)
            .mapError { ProtocolError.TransportFailure(it) }
            .flatMap { stream -> start(sessionId, stream, request.workingDirectory ?: ROOT_DIRECTORY) }
    }

    override suspend fun sendCommand(sessionId: SessionId, command: AgentCommand): Outcome<Unit, ProtocolError> {
        val session = sessions[sessionId] ?: return noSession()
        return when (command) {
            is AgentCommand.Prompt -> session.prompt(command.text)
            is AgentCommand.PermissionDecision -> session.decide(command)
            is AgentCommand.ElicitationResponse -> Outcome.err(ProtocolError.UnsupportedMethod("elicitation"))
        }
    }

    override suspend fun cancel(sessionId: SessionId, reason: String): Outcome<Unit, ProtocolError> =
        sessions[sessionId]?.cancel() ?: noSession()

    override suspend fun close(sessionId: SessionId): Outcome<Unit, ProtocolError> {
        val session = sessions.remove(sessionId) ?: return Outcome.ok(Unit)
        return session.close()
    }

    private suspend fun start(sessionId: SessionId, stream: ExecStream, cwd: String): Outcome<Unit, ProtocolError> {
        val session = AcpSession(sessionId, agentId, stream, flowFor(sessionId), clock)
        sessions[sessionId] = session
        session.reader = AcpInbound(session).startReader(scope)
        val sent = session.handshake(cwd)
        if (sent.isErr) close(sessionId)
        return sent
    }

    private fun flowFor(sessionId: SessionId): MutableSharedFlow<AgentEvent> = flows.getOrPut(sessionId) {
        MutableSharedFlow(extraBufferCapacity = EVENT_BUFFER, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }

    private fun noSession(): Outcome<Nothing, ProtocolError> = Outcome.err(
        ProtocolError.TransportFailure(TransportError.Disconnected("No open ACP session")),
    )

    private companion object {
        const val EVENT_BUFFER = 256
        const val ROOT_DIRECTORY = "/"
        val SUPPORTED = setOf(
            ProtocolCapability.STREAMING_TEXT,
            ProtocolCapability.TOOL_CALLS,
            ProtocolCapability.DIFFS,
            ProtocolCapability.PERMISSIONS,
            ProtocolCapability.CANCELLATION,
        )
    }
}

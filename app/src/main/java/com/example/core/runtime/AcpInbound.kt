package com.example.core.runtime

import com.example.core.acp.AcpCodec
import com.example.core.acp.AcpEventMapper
import com.example.core.acp.AcpLineFramer
import com.example.core.acp.AcpMessage
import com.example.core.acp.text
import com.example.core.contracts.AgentEvent
import com.example.core.contracts.AgentLifecycleState
import com.example.core.contracts.Outcome
import com.example.core.contracts.ProtocolError
import com.example.core.contracts.TransportError
import com.example.core.contracts.flatMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

private const val METHOD_PERMISSION = "session/request_permission"
private const val METHOD_NOT_FOUND = -32601

/** Inbound half of one ACP agent process: frames stdout, maps frames to events, answers agent requests. */
internal class AcpInbound(private val session: AcpSession) {
    fun startReader(scope: CoroutineScope): Job = scope.launch { read() }

    private suspend fun read() {
        val framer = AcpLineFramer()
        session.stream.output
            .catch { cause ->
                if (!session.closing) failure(TransportError.IoFailure(cause.message ?: "Agent stream failed"))
            }
            .collect { bytes -> framer.feed(bytes).forEach { handle(it) } }
        session.remoteSessionId.complete(null)
        if (!session.closing) {
            session.events.emit(
                AgentEvent.StatusChanged(
                    session.sessionId,
                    session.agentId,
                    session.clock(),
                    AgentLifecycleState.ERROR,
                    message = "Agent process exited",
                ),
            )
        }
    }

    private suspend fun failure(error: TransportError) = session.events.emit(
        AgentEvent.ProtocolFailure(
            session.sessionId,
            session.agentId,
            session.clock(),
            ProtocolError.TransportFailure(error),
        ),
    )

    private suspend fun handle(line: Outcome<String, ProtocolError>) {
        when (val message = line.flatMap { AcpCodec.decode(it) }) {
            is Outcome.Err -> session.events.emit(
                AgentEvent.ProtocolFailure(session.sessionId, session.agentId, session.clock(), message.error),
            )
            is Outcome.Ok -> dispatch(message.value)
        }
    }

    private suspend fun dispatch(message: AcpMessage) {
        completeHandshake(message)
        if (message is AcpMessage.Request) answer(message)
        AcpEventMapper.map(message, session.sessionId, session.agentId, session.clock())
            .forEach { session.events.emit(it) }
    }

    private fun completeHandshake(message: AcpMessage) {
        val (id, remote) = when (message) {
            is AcpMessage.Response -> message.id to message.result?.text("sessionId")
            is AcpMessage.Failure -> message.id to null
            else -> return
        }
        if (id?.content == NEW_SESSION_ID.toString()) session.remoteSessionId.complete(remote)
    }

    /** Permission requests wait for the user; any other agent request gets a JSON-RPC method-not-found reply. */
    private suspend fun answer(request: AcpMessage.Request) {
        if (request.method == METHOD_PERMISSION) {
            session.permissions[request.id.content] = PendingPermission.from(request)
        } else {
            session.send(AcpMessage.Failure(request.id, METHOD_NOT_FOUND, "Method not found: ${request.method}"))
        }
    }
}

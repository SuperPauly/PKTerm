package com.example.core.runtime

import com.example.core.acp.AcpCodec
import com.example.core.acp.AcpMessage
import com.example.core.acp.AcpRequests
import com.example.core.acp.text
import com.example.core.contracts.AgentCommand
import com.example.core.contracts.AgentEvent
import com.example.core.contracts.AgentId
import com.example.core.contracts.AgentLifecycleState
import com.example.core.contracts.ExecStream
import com.example.core.contracts.Outcome
import com.example.core.contracts.ProtocolError
import com.example.core.contracts.SessionId
import com.example.core.contracts.TransportError
import com.example.core.contracts.flatMap
import com.example.core.contracts.mapError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

internal const val INITIALIZE_ID = 0
internal const val NEW_SESSION_ID = 1
private const val FIRST_REQUEST_ID = 2
private const val HANDSHAKE_TIMEOUT_MS = 10_000L

/** Permission request waiting for the user, with the agent's own allow/reject option ids. */
internal data class PendingPermission(
    val id: JsonPrimitive,
    val allowOptionId: String?,
    val rejectOptionId: String?,
) {
    companion object {
        fun from(request: AcpMessage.Request): PendingPermission {
            val options = (request.params?.get("options") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

            fun optionId(prefix: String) =
                options.firstOrNull { it.text("kind")?.startsWith(prefix) == true }?.text("optionId")
            return PendingPermission(request.id, optionId("allow"), optionId("reject"))
        }
    }
}

/** Outbound half of one ACP agent process: handshake, prompt, cancel and permission replies. */
internal class AcpSession(
    val sessionId: SessionId,
    val agentId: AgentId,
    val stream: ExecStream,
    val events: MutableSharedFlow<AgentEvent>,
    val clock: () -> Long,
) {
    /** The agent's own session id from `session/new`; null when the handshake failed or the process ended. */
    val remoteSessionId = CompletableDeferred<String?>()
    val permissions = ConcurrentHashMap<String, PendingPermission>()

    @Volatile
    var closing = false
    var reader: Job? = null
    private val ids = AtomicInteger(FIRST_REQUEST_ID)
    private val writeLock = Mutex()

    suspend fun send(message: AcpMessage): Outcome<Unit, ProtocolError> = writeLock.withLock {
        stream.write((AcpCodec.encode(message) + "\n").encodeToByteArray())
    }.mapError { ProtocolError.TransportFailure(it) }

    suspend fun handshake(cwd: String): Outcome<Unit, ProtocolError> =
        send(AcpRequests.initialize(INITIALIZE_ID)).flatMap { send(AcpRequests.newSession(NEW_SESSION_ID, cwd)) }

    suspend fun prompt(text: String): Outcome<Unit, ProtocolError> = withRemote { remote ->
        events.emit(AgentEvent.StatusChanged(sessionId, agentId, clock(), AgentLifecycleState.WORKING))
        send(AcpRequests.prompt(ids.getAndIncrement(), remote, text))
    }

    suspend fun cancel(): Outcome<Unit, ProtocolError> = withRemote { send(AcpRequests.cancel(it)) }

    suspend fun decide(decision: AgentCommand.PermissionDecision): Outcome<Unit, ProtocolError> {
        val pending = permissions.remove(decision.requestId)
            ?: return Outcome.err(ProtocolError.MalformedFrame("Unknown permission request ${decision.requestId}"))
        val optionId = if (decision.granted) pending.allowOptionId else pending.rejectOptionId
        return send(AcpMessage.Response(pending.id, permissionOutcome(optionId)))
    }

    suspend fun close(): Outcome<Unit, ProtocolError> {
        closing = true
        val closed = stream.close().mapError { ProtocolError.TransportFailure(it) }
        reader?.cancel()
        return closed
    }

    private suspend fun withRemote(
        block: suspend (String) -> Outcome<Unit, ProtocolError>,
    ): Outcome<Unit, ProtocolError> {
        val remote = withTimeoutOrNull(HANDSHAKE_TIMEOUT_MS) { remoteSessionId.await() }
            ?: return Outcome.err(
                ProtocolError.TransportFailure(TransportError.Disconnected("ACP session was not established")),
            )
        return block(remote)
    }
}

private fun permissionOutcome(optionId: String?): JsonObject = buildJsonObject {
    put(
        "outcome",
        buildJsonObject {
            if (optionId == null) {
                put("outcome", "cancelled")
            } else {
                put("outcome", "selected")
                put("optionId", optionId)
            }
        },
    )
}

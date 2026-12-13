package com.example.core.acp

import com.example.core.contracts.AgentEvent
import com.example.core.contracts.AgentId
import com.example.core.contracts.AgentLifecycleState
import com.example.core.contracts.ArtifactId
import com.example.core.contracts.ProtocolError
import com.example.core.contracts.SessionId
import com.example.core.contracts.ToolCallStatus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Maps decoded ACP frames to [AgentEvent]s. Unknown methods surface as
 * [ProtocolError.UnsupportedMethod]; unknown `session/update` kinds are ignored so newer
 * agents keep working.
 */
object AcpEventMapper {
    fun map(message: AcpMessage, sessionId: SessionId, agentId: AgentId, nowMs: Long): List<AgentEvent> =
        Mapping(sessionId, agentId, nowMs).map(message)
}

private const val METHOD_UPDATE = "session/update"
private const val METHOD_PERMISSION = "session/request_permission"
private const val DEFAULT_PERMISSION_ACTION = "Permission requested"

private class Mapping(
    private val sessionId: SessionId,
    private val agentId: AgentId,
    private val nowMs: Long,
) {
    fun map(message: AcpMessage): List<AgentEvent> = when (message) {
        is AcpMessage.Notification ->
            if (message.method == METHOD_UPDATE) {
                update(message.params)
            } else {
                protocolFailure(ProtocolError.UnsupportedMethod(message.method))
            }
        is AcpMessage.Request ->
            if (message.method == METHOD_PERMISSION) {
                permission(message)
            } else {
                protocolFailure(ProtocolError.UnsupportedMethod(message.method))
            }
        is AcpMessage.Response -> stopReason(message.result)
        is AcpMessage.Failure -> failure(message)
    }

    private fun update(params: JsonObject?): List<AgentEvent> {
        val update = params?.get("update") as? JsonObject ?: return emptyList()
        return when (update.text("sessionUpdate")) {
            "agent_message_chunk" -> textDelta(update)
            "tool_call" -> toolCall(update, ToolCallStatus.PENDING)
            "tool_call_update" -> toolCall(update, ToolCallStatus.RUNNING)
            else -> emptyList()
        }
    }

    private fun textDelta(update: JsonObject): List<AgentEvent> {
        val chunk = (update["content"] as? JsonObject)?.text("text") ?: return emptyList()
        return listOf(AgentEvent.TextDelta(sessionId, agentId, nowMs, chunk))
    }

    private fun toolCall(update: JsonObject, defaultStatus: ToolCallStatus): List<AgentEvent> {
        val callId = update.text("toolCallId")?.takeIf { it.isNotBlank() }
            ?: return protocolFailure(ProtocolError.MalformedFrame("tool call without toolCallId"))
        val status = when (update.text("status")) {
            "pending" -> ToolCallStatus.PENDING
            "in_progress" -> ToolCallStatus.RUNNING
            "completed" -> ToolCallStatus.SUCCEEDED
            "failed" -> ToolCallStatus.FAILED
            else -> defaultStatus
        }
        val name = update.text("title")?.takeIf { it.isNotBlank() } ?: callId
        return listOf<AgentEvent>(AgentEvent.ToolCallUpdated(sessionId, agentId, nowMs, callId, name, status)) +
            diffArtifacts(callId, update["content"])
    }

    private fun diffArtifacts(callId: String, content: JsonElement?): List<AgentEvent> =
        (content as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { it.text("type") == "diff" }
            .mapNotNull { it.text("path")?.takeIf(String::isNotBlank) }
            .map { path ->
                AgentEvent.ArtifactProduced(sessionId, agentId, nowMs, ArtifactId("$callId:$path"), "diff", path)
            }

    private fun permission(request: AcpMessage.Request): List<AgentEvent> {
        val requestId = request.id.content.takeIf { it.isNotBlank() }
            ?: return protocolFailure(ProtocolError.MalformedFrame("permission request without id"))
        val action = (request.params?.get("toolCall") as? JsonObject)?.text("title")?.takeIf { it.isNotBlank() }
            ?: DEFAULT_PERMISSION_ACTION
        return listOf(AgentEvent.PermissionRequested(sessionId, agentId, nowMs, requestId, action))
    }

    private fun stopReason(result: JsonObject?): List<AgentEvent> {
        val reason = result?.text("stopReason") ?: return emptyList()
        val state = when (reason) {
            "cancelled" -> AgentLifecycleState.CANCELLED
            "refusal" -> AgentLifecycleState.ERROR
            else -> AgentLifecycleState.DONE
        }
        return status(state)
    }

    private fun failure(failure: AcpMessage.Failure): List<AgentEvent> =
        if (failure.code == ProtocolError.JSON_RPC_CANCELLED_CODE) {
            status(AgentLifecycleState.CANCELLED)
        } else {
            protocolFailure(ProtocolError.RemoteFailure(failure.code, failure.message))
        }

    private fun status(state: AgentLifecycleState): List<AgentEvent> =
        listOf(AgentEvent.StatusChanged(sessionId, agentId, nowMs, state))

    private fun protocolFailure(error: ProtocolError): List<AgentEvent> =
        listOf(AgentEvent.ProtocolFailure(sessionId, agentId, nowMs, error))
}

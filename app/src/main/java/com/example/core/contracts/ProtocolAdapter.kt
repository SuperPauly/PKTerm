package com.example.core.contracts

import kotlinx.coroutines.flow.Flow

/**
 * Open protocol adapter contract for agent runtimes (e.g. ACP over stdio/SSH,
 * OSC 7501/3008 terminal streams, or A2C-SMCP).
 *
 * Implementations normalize wire-specific messages into [AgentEvent] streams
 * and return typed [Outcome] failures instead of leaking transport exceptions.
 */
interface ProtocolAdapter {
    val protocolId: ProtocolId
    val displayName: String

    fun supports(capability: ProtocolCapability): Boolean

    fun observeEvents(sessionId: SessionId): Flow<AgentEvent>

    suspend fun sendCommand(
        sessionId: SessionId,
        command: AgentCommand,
    ): Outcome<Unit, ProtocolError>

    suspend fun cancel(
        sessionId: SessionId,
        reason: String = "",
    ): Outcome<Unit, ProtocolError>
}

enum class ProtocolCapability {
    STREAMING_TEXT,
    TOOL_CALLS,
    DIFFS,
    PERMISSIONS,
    ELICITATION,
    CANCELLATION,
    HIERARCHICAL_SUBAGENTS,
}

sealed interface AgentCommand {
    data class Prompt(
        val text: String,
        val metadata: Map<String, String> = emptyMap(),
    ) : AgentCommand {
        init {
            require(text.isNotBlank()) { "AgentCommand.Prompt text must not be blank" }
        }
    }

    data class PermissionDecision(
        val requestId: String,
        val granted: Boolean,
        val rememberScope: String? = null,
    ) : AgentCommand {
        init {
            require(requestId.isNotBlank()) { "PermissionDecision requestId must not be blank" }
        }
    }

    data class ElicitationResponse(
        val requestId: String,
        val accepted: Boolean,
        val values: Map<String, String> = emptyMap(),
    ) : AgentCommand {
        init {
            require(requestId.isNotBlank()) { "ElicitationResponse requestId must not be blank" }
        }
    }
}

enum class AgentLifecycleState {
    IDLE,
    WORKING,
    BLOCKED,
    DONE,
    ERROR,
    CANCELLED,
}

sealed interface AgentEvent {
    val sessionId: SessionId
    val agentId: AgentId
    val timestampMs: Long

    data class StatusChanged(
        override val sessionId: SessionId,
        override val agentId: AgentId,
        override val timestampMs: Long,
        val state: AgentLifecycleState,
        val title: String = "",
        val message: String? = null,
        val progressPercent: Int? = null,
        val parentAgentId: AgentId? = null,
    ) : AgentEvent {
        init {
            require(
                progressPercent == null ||
                    progressPercent in MIN_PROGRESS_PERCENT..MAX_PROGRESS_PERCENT,
            ) {
                "StatusChanged progressPercent ($progressPercent) must be within " +
                    "$MIN_PROGRESS_PERCENT..$MAX_PROGRESS_PERCENT"
            }
        }

        companion object {
            const val MIN_PROGRESS_PERCENT: Int = 0
            const val MAX_PROGRESS_PERCENT: Int = 100
        }
    }

    data class TextDelta(
        override val sessionId: SessionId,
        override val agentId: AgentId,
        override val timestampMs: Long,
        val chunk: String,
        val isFinal: Boolean = false,
    ) : AgentEvent

    data class ToolCallUpdated(
        override val sessionId: SessionId,
        override val agentId: AgentId,
        override val timestampMs: Long,
        val callId: String,
        val toolName: String,
        val status: ToolCallStatus,
        val summary: String = "",
    ) : AgentEvent {
        init {
            require(callId.isNotBlank()) { "ToolCallUpdated callId must not be blank" }
            require(toolName.isNotBlank()) { "ToolCallUpdated toolName must not be blank" }
        }
    }

    data class PermissionRequested(
        override val sessionId: SessionId,
        override val agentId: AgentId,
        override val timestampMs: Long,
        val requestId: String,
        val action: String,
        val details: String = "",
    ) : AgentEvent {
        init {
            require(requestId.isNotBlank()) { "PermissionRequested requestId must not be blank" }
            require(action.isNotBlank()) { "PermissionRequested action must not be blank" }
        }
    }

    data class ArtifactProduced(
        override val sessionId: SessionId,
        override val agentId: AgentId,
        override val timestampMs: Long,
        val artifactId: ArtifactId,
        val kind: String,
        val title: String,
    ) : AgentEvent {
        init {
            require(kind.isNotBlank()) { "ArtifactProduced kind must not be blank" }
            require(title.isNotBlank()) { "ArtifactProduced title must not be blank" }
        }
    }

    data class ProtocolFailure(
        override val sessionId: SessionId,
        override val agentId: AgentId,
        override val timestampMs: Long,
        val error: ProtocolError,
    ) : AgentEvent
}

enum class ToolCallStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
}

sealed interface ProtocolError {
    val message: String

    data class MalformedFrame(
        override val message: String,
        val rawSnippet: String = "",
    ) : ProtocolError

    data class UnsupportedMethod(
        val method: String,
        override val message: String = "Unsupported method: $method",
    ) : ProtocolError

    data class Cancelled(
        val code: Int = JSON_RPC_CANCELLED_CODE,
        override val message: String = "Request cancelled",
    ) : ProtocolError

    data class TransportFailure(
        val cause: TransportError,
        override val message: String = cause.message,
    ) : ProtocolError

    data class RemoteFailure(
        val code: Int,
        override val message: String,
    ) : ProtocolError

    companion object {
        const val JSON_RPC_CANCELLED_CODE: Int = -32800
    }
}

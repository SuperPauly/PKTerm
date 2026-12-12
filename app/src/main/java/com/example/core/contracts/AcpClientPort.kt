package com.example.core.contracts

/**
 * ACP client over a stdio exec stream. Events and commands go through the inherited
 * [ProtocolAdapter] surface; this adds only the agent process lifecycle for one [SessionId].
 */
interface AcpClientPort : ProtocolAdapter {
    /** Starts the agent process described by [request] and binds it to [sessionId]. */
    suspend fun open(sessionId: SessionId, request: ExecRequest): Outcome<Unit, ProtocolError>

    /** Stops the agent process for [sessionId]. Closing an unknown session is a no-op. */
    suspend fun close(sessionId: SessionId): Outcome<Unit, ProtocolError>
}

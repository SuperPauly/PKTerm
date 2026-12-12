package com.example.core.contracts

import kotlinx.coroutines.flow.Flow

/**
 * Long-lived, non-PTY exec channel (stdin/stdout of one remote or local process).
 * Unlike [MachineTransport.exec], it does not wait for the process to finish.
 */
interface ExecStream {
    /** Raw stdout bytes. Completes when the process ends. */
    val output: Flow<ByteArray>

    suspend fun write(bytes: ByteArray): Outcome<Unit, TransportError>

    suspend fun close(): Outcome<Unit, TransportError>
}

/** Implemented by transports that can keep an exec channel open. */
fun interface ExecStreamOpener {
    /** [ExecRequest.allocatePty] must be false: framed protocols cannot tolerate a PTY. */
    suspend fun openExecStream(request: ExecRequest): Outcome<ExecStream, TransportError>
}

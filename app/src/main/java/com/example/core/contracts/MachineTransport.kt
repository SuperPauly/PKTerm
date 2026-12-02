package com.example.core.contracts

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Pure transport abstraction for interactive shells and non-PTY exec streams across
 * local Alpine PRoot and remote SSH machines.
 *
 * Keeps transport lifecycles decoupled from JSch, Android processes, Room, and Compose.
 */
interface MachineTransport {
    val machineId: MachineId
    val kind: TransportKind
    val connectionState: StateFlow<TransportState>

    suspend fun connect(): Outcome<Unit, TransportError>

    suspend fun disconnect(): Outcome<Unit, TransportError>

    suspend fun openShell(
        tabId: TabId,
        size: TerminalSize = TerminalSize.DEFAULT,
    ): Outcome<ShellStream, TransportError>

    suspend fun exec(
        request: ExecRequest,
    ): Outcome<ExecResult, TransportError>
}

interface ShellStream {
    val tabId: TabId
    val output: Flow<ByteArray>

    suspend fun write(bytes: ByteArray): Outcome<Unit, TransportError>

    suspend fun resize(size: TerminalSize): Outcome<Unit, TransportError>

    suspend fun close(): Outcome<Unit, TransportError>
}

enum class TransportKind {
    LOCAL_ALPINE,
    SSH,
}

sealed interface TransportState {
    data object Disconnected : TransportState

    data object Connecting : TransportState

    data object Connected : TransportState

    data class Reconnecting(val attempt: Int) : TransportState {
        init {
            require(attempt >= 1) { "Reconnecting attempt ($attempt) must be >= 1" }
        }
    }

    data class Failed(val error: TransportError) : TransportState
}

data class TerminalSize(
    val columns: Int,
    val rows: Int,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
) {
    init {
        require(columns > 0) { "TerminalSize columns ($columns) must be > 0" }
        require(rows > 0) { "TerminalSize rows ($rows) must be > 0" }
        require(widthPx >= 0) { "TerminalSize widthPx ($widthPx) must be >= 0" }
        require(heightPx >= 0) { "TerminalSize heightPx ($heightPx) must be >= 0" }
    }

    companion object {
        val DEFAULT: TerminalSize = TerminalSize(columns = 80, rows = 24)
    }
}

data class ExecRequest(
    val command: String,
    val workingDirectory: String? = null,
    val environment: Map<String, String> = emptyMap(),
    val allocatePty: Boolean = false,
    val timeoutMs: Long? = null,
) {
    init {
        require(command.isNotBlank()) { "ExecRequest command must not be blank" }
        require(workingDirectory == null || workingDirectory.isNotBlank()) {
            "ExecRequest workingDirectory must not be blank when provided"
        }
        require(timeoutMs == null || timeoutMs > 0L) {
            "ExecRequest timeoutMs ($timeoutMs) must be > 0 when provided"
        }
    }
}

data class ExecResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String = "",
) {
    val isSuccess: Boolean
        get() = exitCode == 0
}

sealed interface TransportError {
    val message: String

    data class AuthenticationFailed(
        override val message: String,
    ) : TransportError

    data class HostKeyRejected(
        val host: String,
        val fingerprint: String = "",
        override val message: String = "Host key rejected for $host",
    ) : TransportError

    data class Unreachable(
        override val message: String,
    ) : TransportError

    data class TimedOut(
        val timeoutMs: Long,
        override val message: String = "Transport operation timed out after ${timeoutMs}ms",
    ) : TransportError

    data class Disconnected(
        override val message: String = "Transport is disconnected",
    ) : TransportError

    data class IoFailure(
        override val message: String,
    ) : TransportError
}

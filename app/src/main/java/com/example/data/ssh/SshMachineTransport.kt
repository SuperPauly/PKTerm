package com.example.data.ssh

import com.example.core.contracts.ExecRequest
import com.example.core.contracts.ExecResult
import com.example.core.contracts.ExecStream
import com.example.core.contracts.ExecStreamOpener
import com.example.core.contracts.MachineId
import com.example.core.contracts.MachineTransport
import com.example.core.contracts.Outcome
import com.example.core.contracts.ShellStream
import com.example.core.contracts.TabId
import com.example.core.contracts.TerminalSize
import com.example.core.contracts.TransportError
import com.example.core.contracts.TransportKind
import com.example.core.contracts.TransportState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Keeps the existing JSch PTY, host-key, port-forward and reconnect behavior during cutover. */
class SshMachineTransport(
    scope: CoroutineScope,
    private val client: SshClientManager,
    private val output: Flow<ByteArray>,
) : MachineTransport, ExecStreamOpener {
    override val machineId = MachineId(client.hostConfig.id)
    override val kind = TransportKind.SSH
    override val connectionState = client.status.map { status ->
        when (status) {
            SshConnectionStatus.CONNECTING -> TransportState.Connecting
            SshConnectionStatus.CONNECTED -> TransportState.Connected
            SshConnectionStatus.ERROR -> TransportState.Failed(connectionError())
            else -> TransportState.Disconnected
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(), TransportState.Disconnected)

    override suspend fun connect(): Outcome<Unit, TransportError> = Outcome.ok(Unit)

    override suspend fun openShell(tabId: TabId, size: TerminalSize): Outcome<ShellStream, TransportError> {
        client.connect(size.columns, size.rows, size.widthPx, size.heightPx)
        return if (client.status.value == SshConnectionStatus.CONNECTED) {
            Outcome.ok(ClientShell(tabId))
        } else {
            Outcome.err(connectionError())
        }
    }

    override suspend fun disconnect(): Outcome<Unit, TransportError> {
        client.disconnect()
        return Outcome.ok(Unit)
    }

    override suspend fun exec(request: ExecRequest): Outcome<ExecResult, TransportError> {
        if (request.workingDirectory != null || request.environment.isNotEmpty()) {
            return Outcome.err(TransportError.IoFailure("SSH execution does not accept a working directory or environment"))
        }
        val result = client.executeCommand(
            request.command,
            allocatePty = request.allocatePty,
            timeoutMs = request.timeoutMs ?: DEFAULT_EXEC_TIMEOUT_MS,
        )
        val error = result.errorMessage
        return if (error == null) {
            Outcome.ok(ExecResult(result.exitCode, result.stdout, result.stderr))
        } else {
            Outcome.err(TransportError.IoFailure(error))
        }
    }

    /** Needs the session opened by [openShell]; a standalone stream would repeat the whole handshake. */
    override suspend fun openExecStream(request: ExecRequest): Outcome<ExecStream, TransportError> {
        val session = client.getSession()?.takeIf { it.isConnected }
        return when {
            request.allocatePty || request.workingDirectory != null || request.environment.isNotEmpty() ->
                Outcome.err(TransportError.IoFailure("SSH exec stream does not accept a PTY, working directory or environment"))
            session == null -> Outcome.err(connectionError())
            else -> SshExecStream.open(session, request.command)
        }
    }

    private fun connectionError() = TransportError.Disconnected("SSH shell did not connect")

    private inner class ClientShell(override val tabId: TabId) : ShellStream {
        override val output = this@SshMachineTransport.output

        override suspend fun write(bytes: ByteArray): Outcome<Unit, TransportError> {
            if (client.status.value != SshConnectionStatus.CONNECTED) return Outcome.err(connectionError())
            client.sendBytesSuspend(bytes)
            return Outcome.ok(Unit)
        }

        override suspend fun resize(size: TerminalSize): Outcome<Unit, TransportError> {
            client.resizePty(size.columns, size.rows, size.widthPx, size.heightPx)
            return Outcome.ok(Unit)
        }

        override suspend fun close(): Outcome<Unit, TransportError> = Outcome.ok(Unit)
    }

    private companion object {
        const val DEFAULT_EXEC_TIMEOUT_MS = 30_000L
    }
}

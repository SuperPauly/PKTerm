package com.example.data.linux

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

class LocalAlpineTransport(
    private val startShell: suspend () -> Process,
    private val startCommand: (ExecRequest) -> Process,
) : MachineTransport, ExecStreamOpener {
    override val machineId = MachineId.LOCAL
    override val kind = TransportKind.LOCAL_ALPINE
    private val state = MutableStateFlow<TransportState>(TransportState.Disconnected)
    override val connectionState = state.asStateFlow()
    private var shell: ProcessShell? = null

    override suspend fun connect(): Outcome<Unit, TransportError> {
        state.value = TransportState.Connecting
        return Outcome.ok(Unit)
    }

    override suspend fun openShell(tabId: TabId, size: TerminalSize): Outcome<ShellStream, TransportError> =
        withContext(Dispatchers.IO) {
            if (state.value != TransportState.Connecting) return@withContext Outcome.err(TransportError.Disconnected())
            try {
                val opened = ProcessShell(tabId, startShell())
                shell = opened
                state.value = TransportState.Connected
                Outcome.ok(opened)
            } catch (error: IOException) {
                Outcome.err(TransportError.IoFailure(error.message ?: "Cannot start Alpine shell"))
            } catch (error: IllegalStateException) {
                Outcome.err(TransportError.IoFailure(error.message ?: "Alpine shell is unavailable"))
            }
        }

    override suspend fun disconnect(): Outcome<Unit, TransportError> {
        val closed = shell?.close() ?: Outcome.ok(Unit)
        shell = null
        state.value = TransportState.Disconnected
        return closed
    }

    override suspend fun exec(request: ExecRequest): Outcome<ExecResult, TransportError> = withContext(Dispatchers.IO) {
        if (request.allocatePty || request.environment.isNotEmpty()) {
            return@withContext Outcome.err(TransportError.IoFailure("Alpine exec does not support a PTY or environment overrides"))
        }
        try {
            val timeout = request.timeoutMs
            if (timeout == null) {
                Outcome.ok(runCommand(request))
            } else {
                withTimeoutOrNull(timeout) { Outcome.ok(runCommand(request)) }
                    ?: Outcome.err(TransportError.TimedOut(timeout))
            }
        } catch (error: IOException) {
            Outcome.err(TransportError.IoFailure(error.message ?: "Cannot execute Alpine command"))
        }
    }

    override suspend fun openExecStream(request: ExecRequest): Outcome<ExecStream, TransportError> =
        withContext(Dispatchers.IO) {
            if (request.allocatePty || request.environment.isNotEmpty()) {
                return@withContext Outcome.err(
                    TransportError.IoFailure("Alpine exec stream does not support a PTY or environment overrides"),
                )
            }
            try {
                Outcome.ok(ProcessExecStream(startCommand(request)))
            } catch (error: IOException) {
                Outcome.err(TransportError.IoFailure(error.message ?: "Cannot start Alpine command"))
            }
        }

    private suspend fun runCommand(request: ExecRequest): ExecResult = coroutineScope {
        val process = startCommand(request)
        try {
            process.outputStream.close()
            val stdout = async { process.inputStream.bufferedReader().use { it.readText() } }
            val stderr = async { process.errorStream.bufferedReader().use { it.readText() } }
            val exitCode = runInterruptible { process.waitFor() }
            ExecResult(exitCode, stdout.await(), stderr.await())
        } finally {
            process.destroy()
        }
    }

    /** stderr is drained on a daemon thread: an unread pipe would block the agent and must not reach stdout. */
    private class ProcessExecStream(private val process: Process) : ExecStream {
        init {
            Thread {
                try {
                    process.errorStream.use { discard(it) }
                } catch (ignored: IOException) {
                    // stderr closes when the process is destroyed
                }
            }.apply { isDaemon = true }.start()
        }

        override val output = flow {
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            val input = process.inputStream
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                emit(buffer.copyOf(count))
            }
        }.flowOn(Dispatchers.IO)

        override suspend fun write(bytes: ByteArray): Outcome<Unit, TransportError> = withContext(Dispatchers.IO) {
            try {
                process.outputStream.write(bytes)
                process.outputStream.flush()
                Outcome.ok(Unit)
            } catch (error: IOException) {
                Outcome.err(TransportError.IoFailure(error.message ?: "Cannot write to Alpine command"))
            }
        }

        override suspend fun close(): Outcome<Unit, TransportError> = withContext(Dispatchers.IO) {
            process.destroy()
            Outcome.ok(Unit)
        }

        private fun discard(stream: java.io.InputStream) {
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var count = 0
            while (count >= 0) count = stream.read(buffer)
        }
    }

    private class ProcessShell(override val tabId: TabId, private val process: Process) : ShellStream {
        override val output = flow {
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            val input = process.inputStream
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                emit(buffer.copyOf(count))
            }
        }.flowOn(Dispatchers.IO)

        override suspend fun write(bytes: ByteArray): Outcome<Unit, TransportError> = withContext(Dispatchers.IO) {
            try {
                process.outputStream.write(bytes)
                process.outputStream.flush()
                Outcome.ok(Unit)
            } catch (error: IOException) {
                Outcome.err(TransportError.IoFailure(error.message ?: "Cannot write to Alpine shell"))
            }
        }

        override suspend fun resize(size: TerminalSize): Outcome<Unit, TransportError> = Outcome.ok(Unit)

        override suspend fun close(): Outcome<Unit, TransportError> = withContext(Dispatchers.IO) {
            process.destroy()
            Outcome.ok(Unit)
        }
    }
}

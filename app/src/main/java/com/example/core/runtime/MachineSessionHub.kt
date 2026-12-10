package com.example.core.runtime

import com.example.core.contracts.MachineTransport
import com.example.core.contracts.Outcome
import com.example.core.contracts.ShellStream
import com.example.core.contracts.TabId
import com.example.core.contracts.TerminalSize
import com.example.core.contracts.TransportError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class MachineSessionHub(scope: CoroutineScope) {
    private class Session(val transport: MachineTransport, val shell: ShellStream) {
        val io = Mutex()

        @Volatile
        var closed = false

        suspend fun disconnect(): Outcome<Unit, TransportError> {
            val disconnected: Outcome<Unit, TransportError>
            val result = try {
                shell.close()
            } finally {
                disconnected = transport.disconnect()
            }
            return if (result.isErr) result else disconnected
        }
    }

    private class Reservation(val transport: MachineTransport, var closed: Boolean = false)

    private val sessions = mutableMapOf<TabId, Session>()
    private val opening = mutableMapOf<TabId, Reservation>()
    private val mailbox = Channel<suspend () -> Unit>(Channel.RENDEZVOUS)
    private val worker = scope.launch {
        try {
            for (command in mailbox) command()
        } finally {
            mailbox.cancel()
            withContext(NonCancellable) {
                sessions.values.forEach {
                    it.closed = true
                    it.disconnect()
                }
            }
        }
    }

    suspend fun open(
        tabId: TabId,
        transport: MachineTransport,
        size: TerminalSize = TerminalSize.DEFAULT,
    ): Outcome<ShellStream, TransportError> {
        currentCoroutineContext().ensureActive()
        val reserved = withContext(NonCancellable) { reserve(tabId, transport) }
        return when (reserved) {
            is Outcome.Err -> reserved
            is Outcome.Ok -> openSession(tabId, transport, size)
        }
    }

    private suspend fun reserve(tabId: TabId, transport: MachineTransport): Outcome<Unit, TransportError> =
        submit {
            when {
                tabId in sessions || tabId in opening -> Outcome.err(TransportError.IoFailure("Tab already has a shell"))
                sessions.values.any { it.transport === transport } || opening.values.any { it.transport === transport } ->
                    Outcome.err(TransportError.IoFailure("Transport already owns a shell"))
                else -> {
                    opening[tabId] = Reservation(transport)
                    Outcome.ok(Unit)
                }
            }
        }

    private suspend fun openSession(
        tabId: TabId,
        transport: MachineTransport,
        size: TerminalSize,
    ): Outcome<ShellStream, TransportError> {
        var retained = false
        var pending: Session? = null
        return try {
            currentCoroutineContext().ensureActive()
            when (val connected = transport.connect()) {
                is Outcome.Err -> connected
                is Outcome.Ok -> when (val opened = transport.openShell(tabId, size)) {
                    is Outcome.Err -> opened
                    is Outcome.Ok -> {
                        val session = Session(transport, opened.value)
                        pending = session
                        val caller = currentCoroutineContext()
                        withContext(NonCancellable) {
                            submit {
                                if (!caller.isActive || opening[tabId]?.closed != false) {
                                    return@submit missing(tabId)
                                }
                                opening.remove(tabId)
                                sessions[tabId] = session
                                retained = true
                                opened
                            }
                        }
                    }
                }
            }
        } finally {
            if (!retained) {
                withContext(NonCancellable) {
                    try {
                        pending?.disconnect() ?: transport.disconnect()
                    } finally {
                        if (worker.isActive) {
                            submit {
                                opening.remove(tabId)
                                Outcome.ok(Unit)
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun write(tabId: TabId, bytes: ByteArray): Outcome<Unit, TransportError> {
        val input = bytes.copyOf()
        return useShell(tabId) { it.write(input) }
    }

    suspend fun resize(tabId: TabId, size: TerminalSize): Outcome<Unit, TransportError> =
        useShell(tabId) { it.resize(size) }

    private suspend fun useShell(
        tabId: TabId,
        operation: suspend (ShellStream) -> Outcome<Unit, TransportError>,
    ): Outcome<Unit, TransportError> {
        val session = submit { Outcome.ok(sessions[tabId]) }.getOrNull() ?: return missing(tabId)
        return session.io.withLock { if (session.closed) missing(tabId) else operation(session.shell) }
    }

    suspend fun close(tabId: TabId, expectedShell: ShellStream? = null): Outcome<Unit, TransportError> = withContext(NonCancellable) {
        when (val removed = submit { detach(tabId, expectedShell) }) {
            is Outcome.Err -> removed
            is Outcome.Ok -> removed.value?.let { session ->
                try {
                    session.disconnect()
                } finally {
                    if (worker.isActive) {
                        submit {
                            opening.remove(tabId)
                            Outcome.ok(Unit)
                        }
                    }
                }
            } ?: Outcome.ok(Unit)
        }
    }

    private fun detach(tabId: TabId, expectedShell: ShellStream?): Outcome<Session?, TransportError> {
        val session = sessions[tabId]
        val reservation = opening[tabId]
        return when {
            expectedShell != null && session?.shell !== expectedShell -> missing(tabId)
            session != null -> {
                sessions.remove(tabId)
                opening[tabId] = Reservation(session.transport, closed = true)
                session.closed = true
                Outcome.ok(session)
            }
            reservation != null -> {
                reservation.closed = true
                Outcome.ok(null)
            }
            else -> missing(tabId)
        }
    }

    private fun missing(tabId: TabId) = Outcome.err(TransportError.Disconnected("No shell for tab ${tabId.value}"))

    private suspend fun <T> submit(operation: suspend () -> Outcome<T, TransportError>): Outcome<T, TransportError> {
        val response = CompletableDeferred<Outcome<T, TransportError>>(worker)
        try {
            mailbox.send {
                if (!response.isActive) return@send
                try {
                    response.complete(operation())
                } catch (error: CancellationException) {
                    response.cancel(error)
                    throw error
                } catch (error: IllegalStateException) {
                    response.complete(Outcome.err(TransportError.IoFailure(error.message ?: "Session operation failed")))
                }
            }
            return response.await()
        } catch (error: CancellationException) {
            response.cancel(error)
            throw error
        }
    }
}

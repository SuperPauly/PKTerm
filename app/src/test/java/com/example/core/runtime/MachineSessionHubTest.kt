package com.example.core.runtime

import com.example.core.contracts.ExecRequest
import com.example.core.contracts.ExecResult
import com.example.core.contracts.MachineId
import com.example.core.contracts.MachineTransport
import com.example.core.contracts.Outcome
import com.example.core.contracts.ShellStream
import com.example.core.contracts.TabId
import com.example.core.contracts.TerminalSize
import com.example.core.contracts.TransportKind
import com.example.core.contracts.TransportState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MachineSessionHubTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `a stalled write does not block another tab`() = runTest {
        val hub = MachineSessionHub(backgroundScope)
        val ready = CompletableDeferred<Unit>()
        val left = FakeTransport(TabId("left"))
        val right = FakeTransport(TabId("right"))
        left.shell.beforeWrite = { ready.await() }
        assertTrue(hub.open(left.shell.tabId, left).isOk)
        assertTrue(hub.open(right.shell.tabId, right).isOk)

        val slow = async { hub.write(left.shell.tabId, byteArrayOf(1)) }
        runCurrent()
        val fast = async { hub.write(right.shell.tabId, byteArrayOf(2)) }
        runCurrent()
        val completedWhileStalled = fast.isCompleted
        ready.complete(Unit)

        assertTrue(slow.await().isOk)
        assertTrue(fast.await().isOk)
        assertTrue(completedWhileStalled)
    }

    @Test
    fun `a pending connection does not block another tab`() = runTest {
        val hub = MachineSessionHub(backgroundScope)
        val ready = CompletableDeferred<Unit>()
        val connecting = CompletableDeferred<Unit>()
        val slow = FakeTransport(TabId("slow")) {
            connecting.complete(Unit)
            ready.await()
        }
        val fast = FakeTransport(TabId("fast"))
        val pending = async { hub.open(slow.shell.tabId, slow) }
        connecting.await()

        assertTrue(hub.open(fast.shell.tabId, fast).isOk)
        assertTrue(hub.close(slow.shell.tabId).isOk)
        ready.complete(Unit)

        assertTrue(pending.await().isErr)
        assertTrue(slow.shell.closed)
        assertEquals(TransportState.Disconnected, slow.connectionState.value)
        assertTrue(hub.write(fast.shell.tabId, byteArrayOf(1)).isOk)
        hub.close(fast.shell.tabId)
    }

    @Test
    fun `a canceled opening retains its transport until cleanup completes`() = runTest {
        val hub = MachineSessionHub(backgroundScope)
        val release = CompletableDeferred<Unit>()
        val connecting = CompletableDeferred<Unit>()
        val first = TabId("first")
        val second = TabId("second")
        val transport = FakeTransport(first) {
            connecting.complete(Unit)
            release.await()
        }
        val opening = async { hub.open(first, transport) }
        connecting.await()

        assertTrue(hub.close(first).isOk)
        val reopened = async { hub.open(second, transport) }
        release.complete(Unit)

        assertTrue(opening.await().isErr)
        assertTrue(reopened.await().isErr)
        assertTrue(hub.open(second, transport).isOk)
        hub.close(second)
    }

    @Test
    fun `input and close target exactly one tab`() = runTest {
        val hub = MachineSessionHub(backgroundScope)
        val left = FakeTransport(TabId("left"))
        val right = FakeTransport(TabId("right"))
        assertTrue(hub.open(left.shell.tabId, left).isOk)
        assertTrue(hub.open(right.shell.tabId, right).isOk)

        assertTrue(hub.write(right.shell.tabId, byteArrayOf(1, 2)).isOk)
        assertTrue(hub.close(left.shell.tabId).isOk)

        assertEquals(emptyList<Byte>(), left.shell.input)
        assertEquals(listOf<Byte>(1, 2), right.shell.input)
        assertTrue(left.shell.closed)
        assertEquals(TransportState.Disconnected, left.connectionState.value)
        assertEquals(TransportState.Connected, right.connectionState.value)
        assertTrue(hub.write(left.shell.tabId, byteArrayOf(3)).isErr)
        hub.close(right.shell.tabId)
    }

    private class FakeTransport(tabId: TabId, private val beforeConnect: suspend () -> Unit = {}) : MachineTransport {
        override val machineId = MachineId(tabId.value)
        override val kind = TransportKind.SSH
        override val connectionState = MutableStateFlow<TransportState>(TransportState.Disconnected)
        val shell = FakeShell(tabId)

        override suspend fun connect(): Outcome<Unit, Nothing> {
            beforeConnect()
            connectionState.value = TransportState.Connected
            return Outcome.ok(Unit)
        }

        override suspend fun disconnect(): Outcome<Unit, Nothing> {
            connectionState.value = TransportState.Disconnected
            return Outcome.ok(Unit)
        }

        override suspend fun openShell(tabId: TabId, size: TerminalSize): Outcome<ShellStream, Nothing> = Outcome.ok(shell)

        override suspend fun exec(request: ExecRequest): Outcome<ExecResult, Nothing> = Outcome.ok(ExecResult(0, ""))
    }

    private class FakeShell(override val tabId: TabId) : ShellStream {
        override val output = emptyFlow<ByteArray>()
        val input = mutableListOf<Byte>()
        var closed = false
        var beforeWrite: suspend () -> Unit = {}

        override suspend fun write(bytes: ByteArray): Outcome<Unit, Nothing> {
            beforeWrite()
            input += bytes.toList()
            return Outcome.ok(Unit)
        }

        override suspend fun resize(size: TerminalSize): Outcome<Unit, Nothing> = Outcome.ok(Unit)

        override suspend fun close(): Outcome<Unit, Nothing> {
            closed = true
            return Outcome.ok(Unit)
        }
    }
}

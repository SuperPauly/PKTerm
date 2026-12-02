package com.example.core.contracts

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ContractsInvariantsTest {

    @Test
    fun `feature contribution defaults are empty and specs validate required fields`() {
        val minimal = object : FeatureContribution {
            override val featureId: FeatureId = FeatureId("feature.minimal")
            override val displayName: String = "Minimal"
        }

        assertTrue(minimal.commands.isEmpty())
        assertTrue(minimal.settings.isEmpty())
        assertTrue(minimal.surfaces.isEmpty())

        val cmd = CommandSpec(
            id = CommandId("terminal.split"),
            title = "Split Pane",
            shortcutChord = "Ctrl+Shift+D",
            scopes = setOf(CommandScope.TERMINAL, CommandScope.WORKSPACE),
        )
        assertEquals(CommandSpec.DEFAULT_CATEGORY, cmd.category)

        val surface = SurfaceSpec(
            kind = SurfaceKind.AGENT_CHAT,
            title = "Agent Chat",
            pinToArtifactBar = true,
        )
        assertTrue(surface.supportsMultipleInstances)
        assertTrue(surface.pinToArtifactBar)

        assertThrows(IllegalArgumentException::class.java) {
            CommandSpec(id = CommandId("bad.title"), title = " ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CommandSpec(id = CommandId("bad.scope"), title = "No Scope", scopes = emptySet())
        }
        assertThrows(IllegalArgumentException::class.java) {
            CommandSpec(id = CommandId("bad.chord"), title = "Bad Chord", shortcutChord = "  ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceSpec(kind = SurfaceKind.TERMINAL, title = "")
        }
    }

    @Test
    fun `transport models enforce terminal dimensions exec requests and status invariants`() {
        assertEquals(80, TerminalSize.DEFAULT.columns)
        assertEquals(24, TerminalSize.DEFAULT.rows)

        val okExec = ExecResult(exitCode = 0, stdout = "ok")
        val failExec = ExecResult(exitCode = 127, stdout = "", stderr = "not found")
        assertTrue(okExec.isSuccess)
        assertFalse(failExec.isSuccess)

        val req = ExecRequest(command = "git status --porcelain=v1", allocatePty = false)
        assertFalse(req.allocatePty)

        assertThrows(IllegalArgumentException::class.java) {
            TerminalSize(columns = 0, rows = 24)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TerminalSize(columns = 80, rows = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ExecRequest(command = "   ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ExecRequest(command = "ls", workingDirectory = " ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ExecRequest(command = "ls", timeoutMs = 0L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TransportState.Reconnecting(attempt = 0)
        }
    }

    @Test
    fun `protocol adapter and agent event ADTs compose cleanly with Outcome and Flow`() = runTest {
        val sessionId = SessionId("sess-1")
        val agentId = AgentId("claude")
        val statusEvent = AgentEvent.StatusChanged(
            sessionId = sessionId,
            agentId = agentId,
            timestampMs = 1_000L,
            state = AgentLifecycleState.WORKING,
            title = "Running tests",
            progressPercent = 50,
        )
        val deltaEvent = AgentEvent.TextDelta(
            sessionId = sessionId,
            agentId = agentId,
            timestampMs = 1_050L,
            chunk = "All checks green",
            isFinal = true,
        )

        val fakeAdapter = object : ProtocolAdapter {
            override val protocolId: ProtocolId = ProtocolId("acp-v1")
            override val displayName: String = "ACP v1"

            override fun supports(capability: ProtocolCapability): Boolean =
                capability == ProtocolCapability.STREAMING_TEXT ||
                    capability == ProtocolCapability.CANCELLATION

            override fun observeEvents(sessionId: SessionId): Flow<AgentEvent> =
                flowOf(statusEvent, deltaEvent)

            override suspend fun sendCommand(
                sessionId: SessionId,
                command: AgentCommand,
            ): Outcome<Unit, ProtocolError> = Outcome.ok(Unit)

            override suspend fun cancel(
                sessionId: SessionId,
                reason: String,
            ): Outcome<Unit, ProtocolError> = Outcome.err(ProtocolError.Cancelled())
        }

        assertTrue(fakeAdapter.supports(ProtocolCapability.STREAMING_TEXT))
        assertFalse(fakeAdapter.supports(ProtocolCapability.DIFFS))
        assertEquals(listOf(statusEvent, deltaEvent), fakeAdapter.observeEvents(sessionId).toList())
        assertEquals(
            Outcome.Ok(Unit),
            fakeAdapter.sendCommand(sessionId, AgentCommand.Prompt("check status")),
        )
        val cancelOutcome = fakeAdapter.cancel(sessionId, "user aborted")
        assertEquals(
            ProtocolError.JSON_RPC_CANCELLED_CODE,
            (cancelOutcome.errorOrNull() as ProtocolError.Cancelled).code,
        )

        assertThrows(IllegalArgumentException::class.java) {
            AgentEvent.StatusChanged(
                sessionId = sessionId,
                agentId = agentId,
                timestampMs = 1L,
                state = AgentLifecycleState.WORKING,
                progressPercent = 101,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentCommand.Prompt("  ")
        }
    }

    @Test
    fun `machine transport fake satisfies pure coroutine contract`() = runTest {
        val state = MutableStateFlow<TransportState>(TransportState.Disconnected)
        val fakeTransport = object : MachineTransport {
            override val machineId: MachineId = MachineId.LOCAL
            override val kind: TransportKind = TransportKind.LOCAL_ALPINE
            override val connectionState: StateFlow<TransportState> = state

            override suspend fun connect(): Outcome<Unit, TransportError> {
                state.value = TransportState.Connected
                return Outcome.ok(Unit)
            }

            override suspend fun disconnect(): Outcome<Unit, TransportError> {
                state.value = TransportState.Disconnected
                return Outcome.ok(Unit)
            }

            override suspend fun openShell(
                tabId: TabId,
                size: TerminalSize,
            ): Outcome<ShellStream, TransportError> = Outcome.ok(
                object : ShellStream {
                    override val tabId: TabId = tabId
                    override val output: Flow<ByteArray> = emptyFlow()

                    override suspend fun write(bytes: ByteArray): Outcome<Unit, TransportError> =
                        Outcome.ok(Unit)

                    override suspend fun resize(size: TerminalSize): Outcome<Unit, TransportError> =
                        Outcome.ok(Unit)

                    override suspend fun close(): Outcome<Unit, TransportError> = Outcome.ok(Unit)
                },
            )

            override suspend fun exec(request: ExecRequest): Outcome<ExecResult, TransportError> =
                Outcome.ok(ExecResult(exitCode = 0, stdout = request.command))
        }

        assertEquals(Outcome.Ok(Unit), fakeTransport.connect())
        assertEquals(TransportState.Connected, fakeTransport.connectionState.value)
        val shell = fakeTransport.openShell(TabId("tab-1")).getOrNull()!!
        assertEquals(Outcome.Ok(Unit), shell.resize(TerminalSize(120, 40)))
        assertEquals(Outcome.Ok(Unit), shell.close())
        assertEquals(
            Outcome.Ok(ExecResult(exitCode = 0, stdout = "uname -a")),
            fakeTransport.exec(ExecRequest("uname -a")),
        )
        assertEquals(Outcome.Ok(Unit), fakeTransport.disconnect())
        assertEquals(TransportState.Disconnected, fakeTransport.connectionState.value)
    }
}

package com.example.core.runtime

import com.example.core.contracts.AgentCommand
import com.example.core.contracts.AgentEvent
import com.example.core.contracts.AgentId
import com.example.core.contracts.AgentLifecycleState
import com.example.core.contracts.ExecRequest
import com.example.core.contracts.ExecStream
import com.example.core.contracts.ExecStreamOpener
import com.example.core.contracts.Outcome
import com.example.core.contracts.ProtocolError
import com.example.core.contracts.SessionId
import com.example.core.contracts.TransportError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AcpClientTest {
    private val sid = SessionId("tab-1")
    private val agent = AgentId("agent")

    private class FakeStream : ExecStream {
        val incoming = Channel<ByteArray>(Channel.UNLIMITED)
        val written = mutableListOf<String>()
        var closed = false
        override val output: Flow<ByteArray> = incoming.receiveAsFlow()

        override suspend fun write(bytes: ByteArray): Outcome<Unit, TransportError> {
            written += bytes.decodeToString().trimEnd('\n')
            return Outcome.ok(Unit)
        }

        override suspend fun close(): Outcome<Unit, TransportError> {
            closed = true
            incoming.close()
            return Outcome.ok(Unit)
        }

        fun push(line: String) {
            incoming.trySend((line + "\n").encodeToByteArray())
        }
    }

    private class Rig(val stream: FakeStream, val client: AcpClient, val events: List<AgentEvent>)

    private fun TestScope.rig(): Rig {
        val stream = FakeStream()
        val client = AcpClient(
            opener = ExecStreamOpener { Outcome.ok(stream) },
            scope = backgroundScope,
            agentId = agent,
            clock = { NOW },
        )
        val events = mutableListOf<AgentEvent>()
        backgroundScope.launch { client.observeEvents(sid).toList(events) }
        runCurrent()
        return Rig(stream, client, events)
    }

    private suspend fun TestScope.openRig(): Rig = rig().also {
        it.client.open(sid, ExecRequest("agent", workingDirectory = "/work"))
        it.stream.push(REPLY)
        runCurrent()
    }

    private fun status(state: AgentLifecycleState, message: String? = null) =
        AgentEvent.StatusChanged(sid, agent, NOW, state, message = message)

    @Test
    fun openSendsInitializeThenNewSession() = runTest {
        val r = rig()

        assertTrue(r.client.open(sid, ExecRequest("agent", workingDirectory = "/work")).isOk)

        assertEquals(listOf(INIT, NEW_SESSION), r.stream.written)
    }

    @Test
    fun promptWaitsForRemoteSessionAndReportsWorking() = runTest {
        val r = openRig()

        assertTrue(r.client.sendCommand(sid, AgentCommand.Prompt("hi")).isOk)
        runCurrent()

        assertEquals(PROMPT, r.stream.written.last())
        assertEquals(listOf<AgentEvent>(status(AgentLifecycleState.WORKING)), r.events)
    }

    @Test
    fun agentUpdatesAndStopReasonBecomeEvents() = runTest {
        val r = openRig()

        r.stream.push(TEXT_UPDATE)
        r.stream.push("""{"jsonrpc":"2.0","id":2,"result":{"stopReason":"end_turn"}}""")
        runCurrent()

        assertEquals(
            listOf<AgentEvent>(AgentEvent.TextDelta(sid, agent, NOW, "Hello"), status(AgentLifecycleState.DONE)),
            r.events,
        )
    }

    @Test
    fun permissionDecisionRepliesWithTheAgentsOwnOptionIds() = runTest {
        val r = openRig()
        r.stream.push(PERMISSION)
        runCurrent()

        assertTrue(r.client.sendCommand(sid, AgentCommand.PermissionDecision("7", granted = true)).isOk)
        assertEquals(PERMISSION_ALLOWED, r.stream.written.last())
        assertTrue(r.client.sendCommand(sid, AgentCommand.PermissionDecision("7", granted = false)).isErr)
    }

    @Test
    fun rejectedPermissionSelectsTheRejectOption() = runTest {
        val r = openRig()
        r.stream.push(PERMISSION)
        runCurrent()

        r.client.sendCommand(sid, AgentCommand.PermissionDecision("7", granted = false))

        assertTrue(r.stream.written.last().contains(""""optionId":"reject""""))
    }

    @Test
    fun cancelSendsSessionCancelNotification() = runTest {
        val r = openRig()

        assertTrue(r.client.cancel(sid, "user").isOk)

        assertEquals("""{"jsonrpc":"2.0","method":"session/cancel","params":{"sessionId":"remote_1"}}""", r.stream.written.last())
    }

    @Test
    fun unknownAgentRequestGetsMethodNotFoundAndAnEvent() = runTest {
        val r = openRig()

        r.stream.push("""{"jsonrpc":"2.0","id":9,"method":"fs/read_text_file","params":{}}""")
        runCurrent()

        assertEquals(
            """{"jsonrpc":"2.0","id":9,"error":{"code":-32601,"message":"Method not found: fs/read_text_file"}}""",
            r.stream.written.last(),
        )
        assertEquals(
            listOf<AgentEvent>(
                AgentEvent.ProtocolFailure(sid, agent, NOW, ProtocolError.UnsupportedMethod("fs/read_text_file")),
            ),
            r.events,
        )
    }

    @Test
    fun processExitReportsErrorStatus() = runTest {
        val r = openRig()

        r.stream.incoming.close()
        runCurrent()

        assertEquals(listOf<AgentEvent>(status(AgentLifecycleState.ERROR, "Agent process exited")), r.events)
    }

    @Test
    fun closeStopsTheStreamWithoutAnErrorEvent() = runTest {
        val r = openRig()

        assertTrue(r.client.close(sid).isOk)
        runCurrent()

        assertTrue(r.stream.closed)
        assertEquals(emptyList<AgentEvent>(), r.events)
    }

    @Test
    fun commandsWithoutAnOpenSessionFail() = runTest {
        val r = rig()

        val result = r.client.sendCommand(sid, AgentCommand.Prompt("hi"))

        assertEquals(
            Outcome.Err(ProtocolError.TransportFailure(TransportError.Disconnected("No open ACP session"))),
            result,
        )
    }

    @Test
    fun ptyRequestsAreRejectedBeforeAnythingIsWritten() = runTest {
        val r = rig()

        val result = r.client.open(sid, ExecRequest("agent", allocatePty = true))

        assertTrue(result.isErr)
        assertEquals(emptyList<String>(), r.stream.written)
    }

    private companion object {
        const val NOW = 1_000L
        const val INIT =
            """{"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":1,"clientCapabilities":{}}}"""
        const val NEW_SESSION =
            """{"jsonrpc":"2.0","id":1,"method":"session/new","params":{"cwd":"/work","mcpServers":[]}}"""
        const val REPLY = """{"jsonrpc":"2.0","id":1,"result":{"sessionId":"remote_1"}}"""
        const val PROMPT =
            """{"jsonrpc":"2.0","id":2,"method":"session/prompt","params":{"sessionId":"remote_1","prompt":[{"type":"text","text":"hi"}]}}"""
        const val TEXT_UPDATE =
            """{"jsonrpc":"2.0","method":"session/update","params":{"sessionId":"remote_1","update":{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"Hello"}}}}"""
        const val PERMISSION =
            """{"jsonrpc":"2.0","id":7,"method":"session/request_permission","params":{"sessionId":"remote_1","toolCall":{"toolCallId":"c","title":"Run rm"},"options":[{"optionId":"allow","name":"Allow","kind":"allow_once"},{"optionId":"reject","name":"Reject","kind":"reject_once"}]}}"""
        const val PERMISSION_ALLOWED =
            """{"jsonrpc":"2.0","id":7,"result":{"outcome":{"outcome":"selected","optionId":"allow"}}}"""
    }
}

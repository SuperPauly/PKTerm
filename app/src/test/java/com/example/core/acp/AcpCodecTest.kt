package com.example.core.acp

import com.example.core.contracts.AgentEvent
import com.example.core.contracts.AgentId
import com.example.core.contracts.AgentLifecycleState
import com.example.core.contracts.ArtifactId
import com.example.core.contracts.Outcome
import com.example.core.contracts.ProtocolError
import com.example.core.contracts.SessionId
import com.example.core.contracts.ToolCallStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpCodecTest {
    private val sessionId = SessionId("tab-1")
    private val agentId = AgentId("agent")

    private fun fixture(name: String): ByteArray = javaClass.getResource("/acp/$name")!!.readBytes()

    private fun <T> Outcome<T, ProtocolError>.ok(): T = (this as Outcome.Ok).value

    private fun events(line: String): List<AgentEvent> =
        AcpEventMapper.map(AcpCodec.decode(line).ok(), sessionId, agentId, NOW)

    @Test
    fun replaysPromptTurnIntoAgentEvents() {
        val lines = AcpLineFramer().feed(fixture("prompt_turn.jsonl")).map { it.ok() }

        assertEquals(
            listOf<AgentEvent>(
                AgentEvent.TextDelta(sessionId, agentId, NOW, "Hello"),
                AgentEvent.ToolCallUpdated(sessionId, agentId, NOW, "call_1", "Read config", ToolCallStatus.PENDING),
                AgentEvent.ToolCallUpdated(sessionId, agentId, NOW, "call_1", "call_1", ToolCallStatus.SUCCEEDED),
                AgentEvent.ArtifactProduced(sessionId, agentId, NOW, ArtifactId("call_1:/a.txt"), "diff", "/a.txt"),
                AgentEvent.PermissionRequested(sessionId, agentId, NOW, "7", "Run rm"),
                AgentEvent.StatusChanged(sessionId, agentId, NOW, AgentLifecycleState.DONE),
            ),
            lines.flatMap { events(it) },
        )
    }

    @Test
    fun framerYieldsSameLinesWhenInputArrivesInSmallChunks() {
        val bytes = fixture("prompt_turn.jsonl")
        val framer = AcpLineFramer()
        val chunked = bytes.toList().chunked(7).flatMap { framer.feed(it.toByteArray()) }

        assertEquals(AcpLineFramer().feed(bytes), chunked)
        assertEquals(5, chunked.size)
    }

    @Test
    fun framerKeepsMultiByteCharactersSplitAcrossChunks() {
        val framer = AcpLineFramer()
        val out = "{\"a\":\"\u00e9\"}\n".encodeToByteArray().flatMap { framer.feed(byteArrayOf(it)) }

        assertEquals(listOf<Outcome<String, ProtocolError>>(Outcome.Ok("{\"a\":\"\u00e9\"}")), out)
    }

    @Test
    fun framerSkipsBlankLinesAndTrimsCarriageReturn() {
        val out = AcpLineFramer().feed("\n\r\n{\"ok\":1}\r\n".encodeToByteArray())

        assertEquals(listOf<Outcome<String, ProtocolError>>(Outcome.Ok("{\"ok\":1}")), out)
    }

    @Test
    fun framerRejectsOversizedLineAcrossChunksAndRecovers() {
        val framer = AcpLineFramer(maxLineBytes = 16)
        val first = framer.feed("x".repeat(20).encodeToByteArray())
        val second = framer.feed("xx\n{\"ok\":1}\n".encodeToByteArray())

        assertTrue((first.single() as Outcome.Err).error is ProtocolError.MalformedFrame)
        assertEquals(listOf<Outcome<String, ProtocolError>>(Outcome.Ok("{\"ok\":1}")), second)
    }

    @Test
    fun decodeRejectsMalformedAndNonRpcFrames() {
        listOf("{not json", "[1]", "{\"jsonrpc\":\"1.0\",\"method\":\"x\"}", "{\"jsonrpc\":\"2.0\"}").forEach { line ->
            val error = (AcpCodec.decode(line) as Outcome.Err).error
            assertTrue("$line -> $error", error is ProtocolError.MalformedFrame)
        }
    }

    @Test
    fun unknownMethodBecomesUnsupportedMethodEventInsteadOfThrowing() {
        val result = events("""{"jsonrpc":"2.0","method":"vendor/ping","params":{}}""")

        assertEquals(
            listOf<AgentEvent>(
                AgentEvent.ProtocolFailure(sessionId, agentId, NOW, ProtocolError.UnsupportedMethod("vendor/ping")),
            ),
            result,
        )
    }

    @Test
    fun cancelledErrorAndCancelledStopReasonMapToCancelledStatus() {
        val expected = listOf<AgentEvent>(AgentEvent.StatusChanged(sessionId, agentId, NOW, AgentLifecycleState.CANCELLED))

        assertEquals(expected, events("""{"jsonrpc":"2.0","id":3,"error":{"code":-32800,"message":"Request cancelled"}}"""))
        assertEquals(expected, events("""{"jsonrpc":"2.0","id":3,"result":{"stopReason":"cancelled"}}"""))
    }

    @Test
    fun otherRemoteErrorsBecomeRemoteFailureEvents() {
        val result = events("""{"jsonrpc":"2.0","id":3,"error":{"code":-32603,"message":"boom"}}""")

        assertEquals(
            listOf<AgentEvent>(AgentEvent.ProtocolFailure(sessionId, agentId, NOW, ProtocolError.RemoteFailure(-32603, "boom"))),
            result,
        )
    }

    @Test
    fun encodesCancelAndPromptAsSingleLineJsonRpc() {
        assertEquals(
            """{"jsonrpc":"2.0","method":"session/cancel","params":{"sessionId":"sess_1"}}""",
            AcpCodec.encode(AcpRequests.cancel("sess_1")),
        )
        assertEquals(
            """{"jsonrpc":"2.0","id":3,"method":"session/prompt","params":{"sessionId":"sess_1","prompt":[{"type":"text","text":"hi"}]}}""",
            AcpCodec.encode(AcpRequests.prompt(id = 3, sessionId = "sess_1", text = "hi")),
        )
    }

    private companion object {
        const val NOW = 1_000L
    }
}

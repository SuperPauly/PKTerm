package com.example.data.linux

import com.example.core.contracts.ExecRequest
import com.example.core.contracts.ExecStream
import com.example.core.contracts.Outcome
import com.example.core.contracts.TransportError
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAlpineExecStreamTest {
    private val transport = LocalAlpineTransport(
        startShell = { error("unused") },
        startCommand = { ProcessBuilder("sh", "-c", it.command).start() },
    )

    private fun open(command: String): ExecStream =
        runBlocking { (transport.openExecStream(ExecRequest(command)) as Outcome.Ok).value }

    private fun ExecStream.readAll(): String = runBlocking {
        withTimeout(TIMEOUT_MS) { String(output.toList().fold(ByteArray(0)) { acc, bytes -> acc + bytes }) }
    }

    @Test
    fun writesReachStdinAndStdoutIsStreamedBack() {
        val stream = open("head -n 1")

        runBlocking { stream.write("hello\n".toByteArray()) }

        assertEquals("hello\n", stream.readAll())
        runBlocking { stream.close() }
    }

    @Test
    fun stderrIsDrainedAndNeverMixedIntoStdout() {
        val stream = open("echo noise >&2; echo out")

        assertEquals("out\n", stream.readAll())
        runBlocking { stream.close() }
    }

    @Test
    fun rejectsPtyAndEnvironment() {
        val pty = runBlocking { transport.openExecStream(ExecRequest("true", allocatePty = true)) }
        val env = runBlocking { transport.openExecStream(ExecRequest("true", environment = mapOf("A" to "b"))) }

        assertTrue((pty as Outcome.Err).error is TransportError.IoFailure)
        assertTrue((env as Outcome.Err).error is TransportError.IoFailure)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}

package com.example.data.linux

import com.example.core.contracts.ExecRequest
import com.example.core.contracts.ExecResult
import com.example.core.contracts.Outcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalAlpineTransportTest {
    @Test
    fun `exec returns exit code and captures output streams separately`() = runTest {
        val request = ExecRequest("printf hello; printf warning >&2; exit 7")
        val transport = LocalAlpineTransport(
            startShell = { error("Exec must not start an interactive shell") },
            startCommand = { command -> ProcessBuilder("sh", "-c", command.command).start() },
        )

        assertEquals(Outcome.ok(ExecResult(7, "hello", "warning")), transport.exec(request))
    }
}

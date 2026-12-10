package com.example.data.ssh

import com.example.core.contracts.ExecRequest
import com.example.core.contracts.ExecResult
import com.example.core.contracts.Outcome
import com.example.core.contracts.TransportError
import com.example.data.model.SshHost

internal suspend fun SessionManager.executeReviewCommand(host: SshHost, request: ExecRequest): Outcome<ExecResult, TransportError> {
    val command = request.workingDirectory?.let { directory ->
        "cd '${directory.replace("'", "'\\''")}' 2>/dev/null && ${request.command}"
    } ?: request.command
    val result = executeRemoteCommand(host, command)
    return result.errorMessage?.let { Outcome.Err(TransportError.IoFailure(it)) }
        ?: Outcome.Ok(ExecResult(result.exitCode, result.stdout, result.stderr))
}

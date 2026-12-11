package com.example.feature.gitreview

import com.example.core.contracts.ExecRequest
import com.example.core.contracts.MachinePorts
import com.example.core.contracts.Outcome

class GitReviewShell(private val machine: MachinePorts) {
    suspend fun load(directory: String?): Outcome<GitReviewSnapshot, String> {
        val cwd = directory?.takeUnless(String::isBlank)
        val root = when (val result = read("git rev-parse --show-toplevel", cwd)) {
            is Outcome.Err -> return result
            is Outcome.Ok -> result.value.trim()
        }
        return when (val status = read("git status --porcelain=v1", root)) {
            is Outcome.Err -> status
            is Outcome.Ok -> when (val diff = read("git diff HEAD", root)) {
                is Outcome.Err -> diff
                is Outcome.Ok -> Outcome.Ok(
                    GitReviewSnapshot(
                        GitReviewParser.parsePorcelainStatus(status.value),
                        GitReviewParser.parseUnifiedDiff(diff.value),
                        root,
                    ),
                )
            }
        }
    }

    private suspend fun read(command: String, cwd: String?): Outcome<String, String> = when (val result = machine.exec(ExecRequest(command, cwd))) {
        is Outcome.Err -> Outcome.Err(result.error.message)
        is Outcome.Ok -> if (result.value.isSuccess) {
            Outcome.Ok(result.value.stdout)
        } else {
            Outcome.Err(result.value.stderr.ifBlank { "Could not load Git review." })
        }
    }
}

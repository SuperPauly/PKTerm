package com.example.feature.gitreview

import com.example.core.contracts.ExecRequest
import com.example.core.contracts.MachinePorts
import com.example.core.contracts.Outcome

class GitReviewShell(private val machine: MachinePorts) {
    suspend fun load(directory: String?): Outcome<GitReviewSnapshot, String> {
        val cwd = directory?.takeUnless(String::isBlank)
        return when (val status = read("git status --porcelain=v1", cwd)) {
            is Outcome.Err -> status
            is Outcome.Ok -> when (val diff = read("git diff HEAD", cwd)) {
                is Outcome.Err -> diff
                is Outcome.Ok -> Outcome.Ok(
                    GitReviewSnapshot(
                        GitReviewParser.parsePorcelainStatus(status.value),
                        GitReviewParser.parseUnifiedDiff(diff.value),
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

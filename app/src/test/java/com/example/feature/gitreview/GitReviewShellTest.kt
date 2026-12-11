package com.example.feature.gitreview

import com.example.core.contracts.ExecResult
import com.example.core.contracts.Outcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class GitReviewShellTest {
    @Test
    fun `paths from a subdirectory resolve against the worktree root`() = runTest {
        val shell = GitReviewShell { request ->
            assertEquals(
                if (request.command == "git rev-parse --show-toplevel") "/repo/src" else "/repo",
                request.workingDirectory,
            )
            Outcome.Ok(
                ExecResult(
                    exitCode = 0,
                    stdout = when (request.command) {
                        "git rev-parse --show-toplevel" -> "/repo\n"
                        "git status --porcelain=v1" -> " M src/Main.kt\n"
                        else -> ""
                    },
                ),
            )
        }

        val snapshot = (shell.load("/repo/src") as Outcome.Ok).value

        assertEquals("/repo/src/Main.kt", snapshot.resolveEditorPath(snapshot.status.single().path))
    }
}

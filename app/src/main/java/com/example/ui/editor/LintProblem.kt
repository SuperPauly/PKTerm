package com.example.ui.editor

enum class LintSeverity {
    ERROR,
    WARNING,
    INFO
}

data class LintProblem(
    val line: Int,
    val column: Int = 1,
    val message: String,
    val severity: LintSeverity = LintSeverity.ERROR
)

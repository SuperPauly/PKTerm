package com.example.ui.editor

import java.util.Stack

internal object GoLinter : LanguageLinter {
    // 9. Go Linter
    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    override fun lint(content: String, extension: String): List<LintProblem> {
        val problems = mutableListOf<LintProblem>()
        val lines = content.lines()
        var hasPackage = false
        val braceStack = Stack<Int>() // Line of open '{'

        for (i in lines.indices) {
            val lineNum = i + 1
            val trimmed = lines[i].trim()

            if (trimmed.isEmpty() || trimmed.startsWith("//")) continue

            if (trimmed.startsWith("package ")) {
                hasPackage = true
            }

            for (c in trimmed) {
                if (c == '{') braceStack.push(lineNum)
                if (c == '}') {
                    if (braceStack.isEmpty()) {
                        problems.add(LintProblem(lineNum, 1, "Go: Stray closing brace '}'."))
                    } else {
                        braceStack.pop()
                    }
                }
            }

            // func check: func name(...) must have opening brace
            if (trimmed.startsWith("func ") && !trimmed.contains("{") && !trimmed.endsWith(";")) {
                problems.add(
                    LintProblem(
                        lineNum,
                        lines[i].length,
                        "Go: Function declaration missing opening '{'.",
                        LintSeverity.WARNING
                    )
                )
            }
        }

        if (content.isNotBlank() && !hasPackage) {
            problems.add(LintProblem(1, 1, "Go: File is missing 'package <name>' declaration."))
        }

        while (braceStack.isNotEmpty()) {
            val line = braceStack.pop()
            problems.add(LintProblem(line, 1, "Go: Unclosed brace '{'."))
        }

        return problems
    }
}

package com.example.ui.editor

import java.util.Stack

internal object PythonLinter : LanguageLinter {
    // 8. Python Linter
    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth")
    override fun lint(content: String, extension: String): List<LintProblem> {
        val problems = mutableListOf<LintProblem>()
        val lines = content.lines()
        var hasSeenTabs = false
        var hasSeenSpaces = false
        val bracketStack = Stack<Pair<Char, Int>>()

        val colonKeywords =
            setOf("def", "class", "if", "elif", "else", "for", "while", "try", "except", "finally", "with")

        for (i in lines.indices) {
            val lineNum = i + 1
            val rawLine = lines[i]
            val trimmed = rawLine.trim()

            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            // Indentation consistency check
            val indent = rawLine.takeWhile { it.isWhitespace() }
            if (indent.contains('\t')) hasSeenTabs = true
            if (indent.contains(' ')) hasSeenSpaces = true

            if (hasSeenTabs && hasSeenSpaces) {
                problems.add(
                    LintProblem(
                        lineNum,
                        1,
                        "Python: Inconsistent indentation (mixing tabs and spaces).",
                        LintSeverity.WARNING
                    )
                )
                hasSeenTabs = false // Only alert once
            }

            // Check bracket balance
            for (c in rawLine) {
                when (c) {
                    '(', '[', '{' -> bracketStack.push(Pair(c, lineNum))
                    ')', ']', '}' -> {
                        if (bracketStack.isNotEmpty()) bracketStack.pop()
                    }
                }
            }

            // Keyword ending colon check
            val firstWord = trimmed.split(Regex("\\s+")).firstOrNull() ?: ""
            if (colonKeywords.contains(firstWord)) {
                val clean = trimmed.substringBefore("#").trim()
                if (!clean.endsWith(":")) {
                    problems.add(
                        LintProblem(
                            lineNum,
                            rawLine.length,
                            "Python: Missing colon ':' at end of '$firstWord' statement."
                        )
                    )
                }
            }

            // C-style operators check (++ or --)
            if (trimmed.contains("++") || trimmed.contains("--")) {
                problems.add(
                    LintProblem(lineNum, 1, "Python: '++' and '--' are invalid operators in Python. Use '+= 1'.")
                )
            }
        }

        while (bracketStack.isNotEmpty()) {
            val unclosed = bracketStack.pop()
            problems.add(LintProblem(unclosed.second, 1, "Python: Unclosed '${unclosed.first}'."))
        }

        return problems
    }
}

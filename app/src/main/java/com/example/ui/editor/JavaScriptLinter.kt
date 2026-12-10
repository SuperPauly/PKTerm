package com.example.ui.editor

import java.util.Stack

internal object JavaScriptLinter : LanguageLinter {
    // 4 & 5. JavaScript / TypeScript Linter
    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth", "ComplexCondition", "LoopWithTooManyJumpStatements")
    override fun lint(content: String, extension: String): List<LintProblem> {
        val isTypeScript = extension == "ts" || extension == "tsx"
        val problems = mutableListOf<LintProblem>()
        val lines = content.lines()
        val bracketStack = Stack<Pair<Char, Int>>() // char to line number

        var inBlockComment = false
        var inBacktick = false
        var backtickStartLine = 1

        for (i in lines.indices) {
            val lineNum = i + 1
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.startsWith("//")) continue

            var col = 0
            var inSingle = false
            var inDouble = false

            while (col < line.length) {
                val c = line[col]

                if (inBlockComment) {
                    if (c == '*' && col + 1 < line.length && line[col + 1] == '/') {
                        inBlockComment = false
                        col += 2
                        continue
                    }
                    col++
                    continue
                }

                if (c == '/' && col + 1 < line.length && line[col + 1] == '*') {
                    inBlockComment = true
                    col += 2
                    continue
                }

                if (c == '/' && col + 1 < line.length && line[col + 1] == '/') {
                    break // Rest of line is comment
                }

                if (c == '`' && !inSingle && !inDouble) {
                    inBacktick = !inBacktick
                    if (inBacktick) backtickStartLine = lineNum
                }

                if (!inBacktick) {
                    if (c == '\'' && !inDouble && (col == 0 || line[col - 1] != '\\')) {
                        inSingle = !inSingle
                    } else if (c == '"' && !inSingle && (col == 0 || line[col - 1] != '\\')) {
                        inDouble = !inDouble
                    }
                }

                if (!inSingle && !inDouble && !inBacktick) {
                    when (c) {
                        '{', '(', '[' -> bracketStack.push(Pair(c, lineNum))
                        '}' -> {
                            if (bracketStack.isEmpty() || bracketStack.peek().first != '{') {
                                problems.add(LintProblem(lineNum, col + 1, "Mismatched closing brace '}'."))
                            } else {
                                bracketStack.pop()
                            }
                        }
                        ')' -> {
                            if (bracketStack.isEmpty() || bracketStack.peek().first != '(') {
                                problems.add(LintProblem(lineNum, col + 1, "Mismatched closing parenthesis ')'."))
                            } else {
                                bracketStack.pop()
                            }
                        }
                        ']' -> {
                            if (bracketStack.isEmpty() || bracketStack.peek().first != '[') {
                                problems.add(LintProblem(lineNum, col + 1, "Mismatched closing bracket ']'."))
                            } else {
                                bracketStack.pop()
                            }
                        }
                    }
                }
                col++
            }

            if (inSingle) {
                problems.add(LintProblem(lineNum, line.length, "Unclosed single quote (') on line."))
            }
            if (inDouble) {
                problems.add(LintProblem(lineNum, line.length, "Unclosed double quote (\") on line."))
            }

            // TypeScript specific checks
            if (isTypeScript) {
                if (trimmed.startsWith("interface ") && !trimmed.contains("{") && !line.endsWith(";")) {
                    problems.add(
                        LintProblem(
                            lineNum,
                            line.length,
                            "TypeScript: Interface declaration missing '{' body.",
                            LintSeverity.WARNING
                        )
                    )
                }
            }
        }

        while (bracketStack.isNotEmpty()) {
            val unclosed = bracketStack.pop()
            problems.add(LintProblem(unclosed.second, 1, "Unclosed bracket '${unclosed.first}'."))
        }

        if (inBacktick) {
            problems.add(LintProblem(backtickStartLine, 1, "Unclosed template literal backtick (`) starting here."))
        }

        return problems
    }
}

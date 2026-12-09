package com.example.ui.editor
internal object CssLinter : LanguageLinter {
    // 7. CSS Linter
    @Suppress("CyclomaticComplexMethod", "ComplexCondition")
    override fun lint(content: String, extension: String): List<LintProblem> {
        val problems = mutableListOf<LintProblem>()
        val lines = content.lines()
        var openBraces = 0

        for (i in lines.indices) {
            val lineNum = i + 1
            val trimmed = lines[i].trim()

            if (trimmed.isEmpty() || trimmed.startsWith("/*") || trimmed.startsWith("//")) continue

            for (c in trimmed) {
                if (c == '{') openBraces++
                if (c == '}') openBraces--
            }

            // Inside a ruleset block: verify property: value syntax
            if (openBraces > 0 && trimmed.contains(":") && !trimmed.endsWith("{") && !trimmed.startsWith("@")) {
                if (!trimmed.endsWith(";") && !trimmed.endsWith("}")) {
                    problems.add(
                        LintProblem(
                            lineNum,
                            lines[i].length,
                            "CSS: Missing semicolon ';' at end of property declaration.",
                            LintSeverity.WARNING
                        )
                    )
                }
            }
        }

        if (openBraces > 0) {
            problems.add(LintProblem(lines.size, 1, "CSS: Unclosed ruleset brace '{' in stylesheet."))
        } else if (openBraces < 0) {
            problems.add(LintProblem(lines.size, 1, "CSS: Stray closing brace '}'."))
        }

        return problems
    }
}

package com.example.ui.editor
internal object YamlLinter : LanguageLinter {
    // 1. YAML Linter
    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth", "ComplexCondition")
    override fun lint(content: String, extension: String): List<LintProblem> {
        val problems = mutableListOf<LintProblem>()
        val lines = content.lines()
        for (i in lines.indices) {
            val lineNum = i + 1
            val line = lines[i]
            val trimmed = line.trim()

            // Check for tabs in indentation (fatal in YAML)
            val indent = line.takeWhile { it.isWhitespace() }
            if (indent.contains('\t')) {
                problems.add(
                    LintProblem(lineNum, 1, "YAML syntax error: Tabs are forbidden for indentation. Use spaces.")
                )
            }

            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            // Check key-value missing space after colon: e.g. "key:value" instead of "key: value"
            if (!trimmed.startsWith("-") && trimmed.contains(":") && !trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                val colonIdx = line.indexOf(':')
                if (colonIdx != -1 && colonIdx < line.length - 1) {
                    val afterColon = line[colonIdx + 1]
                    if (afterColon != ' ' && afterColon != '\n' && afterColon != '\r' && !line.substring(colonIdx).startsWith("://")) {
                        problems.add(
                            LintProblem(lineNum, colonIdx + 1, "YAML: Missing space after colon in key-value mapping.")
                        )
                    }
                }
            }

            // Check list item missing space after dash
            if (trimmed.startsWith("-") && trimmed.length > 1 && trimmed[1] != ' ') {
                problems.add(LintProblem(lineNum, line.indexOf('-') + 1, "YAML: Missing space after list dash '-'."))
            }

            // Check unclosed quotes on line
            var singleQuotes = 0
            var doubleQuotes = 0
            for (c in line) {
                if (c == '\'') singleQuotes++
                if (c == '"') doubleQuotes++
            }
            if (singleQuotes % 2 != 0) {
                problems.add(
                    LintProblem(
                        lineNum,
                        line.length,
                        "YAML: Unclosed single quote (') on this line.",
                        LintSeverity.WARNING
                    )
                )
            }
            if (doubleQuotes % 2 != 0) {
                problems.add(
                    LintProblem(
                        lineNum,
                        line.length,
                        "YAML: Unclosed double quote (\") on this line.",
                        LintSeverity.WARNING
                    )
                )
            }
        }
        return problems
    }
}

package com.example.ui.editor

internal object TomlLinter : LanguageLinter {
    // 3. TOML Linter
    override fun lint(content: String, extension: String): List<LintProblem> {
        val problems = mutableListOf<LintProblem>()
        val lines = content.lines()

        for (i in lines.indices) {
            val lineNum = i + 1
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            // Table header check: [table] or [[array]]
            if (trimmed.startsWith("[")) {
                if (!trimmed.endsWith("]")) {
                    problems.add(LintProblem(lineNum, trimmed.length, "TOML: Unclosed table header, expected ']'."))
                }
            } else if (trimmed.contains("=")) {
                val eqIdx = trimmed.indexOf('=')
                val key = trimmed.substring(0, eqIdx).trim()
                if (key.isEmpty()) {
                    problems.add(LintProblem(lineNum, 1, "TOML: Missing key before '=' sign."))
                }
                val value = trimmed.substring(eqIdx + 1).trim()
                if (value.isEmpty()) {
                    problems.add(
                        LintProblem(
                            lineNum,
                            trimmed.length,
                            "TOML: Missing value after '=' sign.",
                            LintSeverity.WARNING
                        )
                    )
                }
                // Check unclosed string in value
                if (value.startsWith("\"") && (!value.endsWith("\"") || value.length == 1)) {
                    problems.add(LintProblem(lineNum, lines[i].length, "TOML: Unclosed string literal."))
                }
            } else {
                problems.add(LintProblem(lineNum, 1, "TOML: Expected key-value pair with '=' or table '[header]'."))
            }
        }
        return problems
    }
}

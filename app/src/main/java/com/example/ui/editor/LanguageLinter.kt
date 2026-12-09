package com.example.ui.editor

internal fun interface LanguageLinter {
    fun lint(content: String, extension: String): List<LintProblem>
}

internal object LanguageLinterRegistry {
    private val linters = mapOf(
        "yaml" to YamlLinter,
        "yml" to YamlLinter,
        "json" to JsonLinter,
        "toml" to TomlLinter,
        "js" to JavaScriptLinter,
        "mjs" to JavaScriptLinter,
        "cjs" to JavaScriptLinter,
        "ts" to JavaScriptLinter,
        "tsx" to JavaScriptLinter,
        "html" to HtmlLinter,
        "htm" to HtmlLinter,
        "css" to CssLinter,
        "scss" to CssLinter,
        "py" to PythonLinter,
        "go" to GoLinter
    )

    fun lint(content: String, fileNameOrPath: String): List<LintProblem> {
        val extension = fileNameOrPath.substringAfterLast('.', "").lowercase()
        return linters[extension]?.lint(content, extension).orEmpty()
    }
}

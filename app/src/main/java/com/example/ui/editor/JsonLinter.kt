package com.example.ui.editor

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal object JsonLinter : LanguageLinter {
    // 2. JSON Linter
    override fun lint(content: String, extension: String): List<LintProblem> {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return emptyList()
        val problems = mutableListOf<LintProblem>()

        try {
            if (trimmed.startsWith("{")) {
                JSONObject(trimmed)
            } else if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                problems.add(LintProblem(1, 1, "JSON must begin with '{' or '['."))
            }
        } catch (e: JSONException) {
            val msg = e.message ?: "Invalid JSON syntax"
            // Extract line if present in message or compute line from character position
            var targetLine = 1
            var targetCol = 1
            val atCharMatch = Regex("character (\\d+)").find(msg)
            if (atCharMatch != null) {
                val charPos = atCharMatch.groupValues[1].toIntOrNull() ?: 0
                val sub = content.take(charPos)
                targetLine = sub.count { it == '\n' } + 1
                targetCol = charPos - (sub.lastIndexOf('\n').takeIf { it != -1 } ?: 0)
            }
            problems.add(LintProblem(targetLine, targetCol, "JSON: $msg"))
        }

        // Check for trailing commas (invalid in standard JSON)
        val lines = content.lines()
        for (i in lines.indices) {
            val line = lines[i].trim()
            if (line.endsWith(",}") || line.endsWith(",]")) {
                problems.add(LintProblem(i + 1, lines[i].length, "JSON: Trailing comma before closing bracket."))
            }
        }

        return problems
    }
}

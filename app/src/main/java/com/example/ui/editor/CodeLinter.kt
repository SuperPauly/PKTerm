package com.example.ui.editor

import org.json.JSONArray
import org.json.JSONObject
import java.util.Stack

enum class LintSeverity {
    ERROR,
    WARNING,
    INFO
}

data class LintProblem(
    val line: Int, // 1-indexed
    val column: Int = 1,
    val message: String,
    val severity: LintSeverity = LintSeverity.ERROR
)

object CodeLinter {

    fun lint(content: String, fileNameOrPath: String): List<LintProblem> {
        val extension = fileNameOrPath.substringAfterLast('.', "").lowercase()
        return when (extension) {
            "yaml", "yml" -> lintYaml(content)
            "json" -> lintJson(content)
            "toml" -> lintToml(content)
            "js", "mjs", "cjs" -> lintJavaScript(content, isTypeScript = false)
            "ts", "tsx" -> lintJavaScript(content, isTypeScript = true)
            "html", "htm" -> lintHtml(content)
            "css", "scss" -> lintCss(content)
            "py" -> lintPython(content)
            "go" -> lintGo(content)
            else -> emptyList()
        }
    }

    // 1. YAML Linter
    private fun lintYaml(content: String): List<LintProblem> {
        val problems = mutableListOf<LintProblem>()
        val lines = content.lines()
        var hasQuotesOpen = false
        var quoteChar = '"'
        var quoteStartLine = 1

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

    // 2. JSON Linter
    private fun lintJson(content: String): List<LintProblem> {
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
        } catch (e: Exception) {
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

    // 3. TOML Linter
    private fun lintToml(content: String): List<LintProblem> {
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

    // 4 & 5. JavaScript / TypeScript Linter
    private fun lintJavaScript(content: String, isTypeScript: Boolean): List<LintProblem> {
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

    // 6. HTML Linter
    private fun lintHtml(content: String): List<LintProblem> {
        val problems = mutableListOf<LintProblem>()
        val lines = content.lines()
        val tagStack = Stack<Pair<String, Int>>()
        val voidTags =
            setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr")

        val tagRegex = Regex("<(/?)(\\w+)([^>]*)>")

        for (i in lines.indices) {
            val lineNum = i + 1
            val line = lines[i]

            // Check unclosed comment
            if (line.contains("<!--") && !line.contains("-->")) {
                // Warning if multiline comment not closed in file
            }

            val matches = tagRegex.findAll(line)
            for (match in matches) {
                val isClosing = match.groupValues[1] == "/"
                val tagName = match.groupValues[2].lowercase()
                val isSelfClosing = match.groupValues[3].trim().endsWith("/") || voidTags.contains(tagName)

                if (isSelfClosing) continue

                if (isClosing) {
                    if (tagStack.isEmpty()) {
                        problems.add(
                            LintProblem(
                                lineNum,
                                match.range.first + 1,
                                "HTML: Stray closing tag '</$tagName>' without matching opening tag."
                            )
                        )
                    } else {
                        val top = tagStack.peek()
                        if (top.first == tagName) {
                            tagStack.pop()
                        } else {
                            problems.add(
                                LintProblem(
                                    lineNum,
                                    match.range.first + 1,
                                    "HTML: Mismatched tag: expected '</${top.first}>' but found '</$tagName>'."
                                )
                            )
                        }
                    }
                } else {
                    tagStack.push(Pair(tagName, lineNum))
                }
            }
        }

        while (tagStack.isNotEmpty()) {
            val unclosed = tagStack.pop()
            problems.add(LintProblem(unclosed.second, 1, "HTML: Unclosed tag '<${unclosed.first}>'."))
        }

        return problems
    }

    // 7. CSS Linter
    private fun lintCss(content: String): List<LintProblem> {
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

    // 8. Python Linter
    private fun lintPython(content: String): List<LintProblem> {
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

    // 9. Go Linter
    private fun lintGo(content: String): List<LintProblem> {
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

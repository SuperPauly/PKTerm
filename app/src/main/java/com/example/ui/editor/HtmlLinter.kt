package com.example.ui.editor

import java.util.Stack

internal object HtmlLinter : LanguageLinter {
    private const val COLUMN_OFFSET = 1
    private const val TAG_CLOSING_GROUP = 1
    private const val TAG_NAME_GROUP = 2
    private const val TAG_ATTRIBUTES_GROUP = 3

    // 6. HTML Linter
    @Suppress("NestedBlockDepth")
    override fun lint(content: String, extension: String): List<LintProblem> {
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
                val isClosing = match.groupValues[TAG_CLOSING_GROUP] == "/"
                val tagName = match.groupValues[TAG_NAME_GROUP].lowercase()
                val isSelfClosing = match.groupValues[TAG_ATTRIBUTES_GROUP].trim().endsWith("/") || voidTags.contains(tagName)

                if (isSelfClosing) continue

                if (isClosing) {
                    if (tagStack.isEmpty()) {
                        problems.add(
                            LintProblem(
                                lineNum,
                                match.range.first + COLUMN_OFFSET,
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
}

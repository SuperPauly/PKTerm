package com.example.ui.terminal

import com.example.kitty.TerminalBuffer
import java.util.regex.PatternSyntaxException

data class ScrollbackSearchMatch(
    val absoluteRow: Long,
    val startCol: Int,
    val endColExclusive: Int,
    val lineText: String
)

object ScrollbackSearchEngine {
    /**
     * Searches across all retained scrollback rows plus the visible screen rows in chronological order
     * (oldest scrollback row to bottom screen row).
     */
    fun search(
        buffer: TerminalBuffer,
        query: String,
        isRegex: Boolean = false,
        ignoreCase: Boolean = true,
        maxMatches: Int = 1000
    ): List<ScrollbackSearchMatch> {
        if (query.isEmpty() || maxMatches <= 0) return emptyList()

        val regex: Regex? = if (isRegex) {
            try {
                val options = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
                Regex(query, options)
            } catch (_: PatternSyntaxException) {
                return emptyList()
            } catch (_: IllegalArgumentException) {
                return emptyList()
            }
        } else {
            null
        }

        val matches = mutableListOf<ScrollbackSearchMatch>()
        val oldestAbsRow = if (buffer.isAlternateBuffer) {
            buffer.totalScrolledRows
        } else {
            buffer.totalScrolledRows - buffer.getScrollbackLinesCount()
        }
        val newestAbsRow = buffer.totalScrolledRows + buffer.rows - 1

        for (absRow in oldestAbsRow..newestAbsRow) {
            val primRow = buffer.getRowAtAbsolute(
                absoluteRow = absRow,
                preferPrimary = !buffer.isAlternateBuffer
            ) ?: continue
            val rowText = primRow.getRowText(buffer.cols, trimTrailingWhitespace = true)
            if (rowText.isEmpty()) continue

            if (regex != null) {
                for (matchResult in regex.findAll(rowText)) {
                    val range = matchResult.range
                    if (range.isEmpty()) continue
                    matches.add(
                        ScrollbackSearchMatch(
                            absoluteRow = absRow,
                            startCol = range.first,
                            endColExclusive = (range.last + 1).coerceAtMost(buffer.cols),
                            lineText = rowText
                        )
                    )
                    if (matches.size >= maxMatches) return matches
                }
            } else {
                var searchFrom = 0
                while (searchFrom < rowText.length) {
                    val foundIdx = rowText.indexOf(query, startIndex = searchFrom, ignoreCase = ignoreCase)
                    if (foundIdx < 0) break
                    val endExclusive = (foundIdx + query.length).coerceAtMost(buffer.cols)
                    matches.add(
                        ScrollbackSearchMatch(
                            absoluteRow = absRow,
                            startCol = foundIdx,
                            endColExclusive = endExclusive,
                            lineText = rowText
                        )
                    )
                    if (matches.size >= maxMatches) return matches
                    searchFrom = foundIdx + query.length.coerceAtLeast(1)
                }
            }
        }

        return matches
    }
}

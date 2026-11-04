package com.example.ui.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

@Composable
fun ScrollbackSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    isRegex: Boolean,
    onToggleRegex: () -> Unit,
    ignoreCase: Boolean,
    onToggleIgnoreCase: () -> Unit,
    matchCount: Int,
    activeMatchIndex: Int,
    onPreviousMatch: () -> Unit,
    onNextMatch: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("scrollback_search_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "Search Scrollback",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp)
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { innerTextField ->
                            if (query.isEmpty()) {
                                Text(
                                    text = if (isRegex) "Regex search scrollback..." else "Search scrollback...",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.5.sp
                                )
                            }
                            innerTextField()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scrollback_search_input")
                    )
                }
            }

            FilterChip(
                selected = isRegex,
                onClick = onToggleRegex,
                label = {
                    Text(
                        ".*",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                },
                modifier = Modifier
                    .height(28.dp)
                    .testTag("scrollback_search_regex_toggle")
            )

            FilterChip(
                selected = !ignoreCase,
                onClick = onToggleIgnoreCase,
                label = { Text("Aa", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                modifier = Modifier
                    .height(28.dp)
                    .testTag("scrollback_search_case_toggle")
            )

            Text(
                text = if (query.isEmpty()) {
                    "0/0"
                } else if (matchCount == 0) {
                    "0 matches"
                } else {
                    "${(activeMatchIndex + 1).coerceIn(1, matchCount)}/$matchCount"
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (query.isNotEmpty() && matchCount == 0) {
                    Color(
                        0xFFF87171
                    )
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.testTag("scrollback_search_count_label")
            )

            IconButton(
                onClick = onPreviousMatch,
                enabled = matchCount > 0,
                modifier = Modifier
                    .size(28.dp)
                    .testTag("scrollback_search_prev_button")
            ) {
                Icon(
                    Icons.Default.KeyboardArrowUp,
                    contentDescription = "Previous Match",
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(
                onClick = onNextMatch,
                enabled = matchCount > 0,
                modifier = Modifier
                    .size(28.dp)
                    .testTag("scrollback_search_next_button")
            ) {
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = "Next Match",
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(28.dp)
                    .testTag("scrollback_search_close_button")
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close Search Bar", modifier = Modifier.size(16.dp))
            }
        }
    }
}

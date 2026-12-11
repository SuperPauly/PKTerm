package com.example.feature.terminal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.example.core.terminal.TerminalCellCoord
import com.example.core.terminal.TerminalSelectionRange
import com.example.kitty.TerminalBuffer
import com.example.ui.terminal.ScrollbackSearchEngine

@Composable
internal fun TerminalScrollbackSearch(
    buffer: TerminalBuffer,
    state: TerminalScrollbackSearchState,
    onSelect: (TerminalSelectionRange) -> Unit,
    onClose: () -> Unit,
) {
    val version by buffer.versionFlow.collectAsState()
    val matches = remember(buffer, version, state.query, state.regex, state.ignoreCase) {
        ScrollbackSearchEngine.search(buffer, state.query, state.regex, state.ignoreCase)
    }

    fun jump(offset: Int) {
        if (matches.isEmpty()) return
        val index = (state.matchIndex + offset).mod(matches.size)
        state.matchIndex = index
        val match = matches[index]
        buffer.scrollToAbsoluteRow(match.absoluteRow.toInt())
        val row = (match.absoluteRow - (buffer.totalScrolledRows - buffer.scrollOffset))
            .toInt()
            .coerceIn(0, (buffer.rows - 1).coerceAtLeast(0))
        onSelect(
            TerminalSelectionRange(
                start = TerminalCellCoord(col = match.startCol, row = row),
                end = TerminalCellCoord(col = (match.endColExclusive - 1).coerceAtLeast(match.startCol), row = row),
            )
        )
    }

    ScrollbackSearchBar(
        query = state.query,
        onQueryChange = {
            state.query = it
            state.matchIndex = 0
        },
        isRegex = state.regex,
        onToggleRegex = {
            state.regex = !state.regex
            state.matchIndex = 0
        },
        ignoreCase = state.ignoreCase,
        onToggleIgnoreCase = {
            state.ignoreCase = !state.ignoreCase
            state.matchIndex = 0
        },
        matchCount = matches.size,
        activeMatchIndex = state.matchIndex,
        onPreviousMatch = { jump(-1) },
        onNextMatch = { jump(1) },
        onClose = onClose,
    )
}

package com.example.feature.terminal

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
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = modifier.fillMaxWidth().testTag("scrollback_search_bar"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Default.Search, contentDescription = "Search Scrollback", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.weight(1f).height(32.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { field ->
                            if (query.isEmpty()) {
                                Text(
                                    text = if (isRegex) "Regex search scrollback..." else "Search scrollback...",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.5.sp,
                                )
                            }
                            field()
                        },
                        modifier = Modifier.fillMaxWidth().testTag("scrollback_search_input"),
                    )
                }
            }
            FilterChip(
                selected = isRegex,
                onClick = onToggleRegex,
                label = { Text(".*", fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) },
                modifier = Modifier.height(28.dp).testTag("scrollback_search_regex_toggle"),
            )
            FilterChip(
                selected = !ignoreCase,
                onClick = onToggleIgnoreCase,
                label = { Text("Aa", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                modifier = Modifier.height(28.dp).testTag("scrollback_search_case_toggle"),
            )
            Text(
                text = when {
                    query.isEmpty() -> "0/0"
                    matchCount == 0 -> "0 matches"
                    else -> "${(activeMatchIndex + 1).coerceIn(1, matchCount)}/$matchCount"
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (query.isNotEmpty() && matchCount == 0) Color(0xFFF87171) else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("scrollback_search_count_label"),
            )
            IconButton(onClick = onPreviousMatch, enabled = matchCount > 0, modifier = Modifier.size(28.dp).testTag("scrollback_search_prev_button")) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous Match", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onNextMatch, enabled = matchCount > 0, modifier = Modifier.size(28.dp).testTag("scrollback_search_next_button")) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next Match", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onClose, modifier = Modifier.size(28.dp).testTag("scrollback_search_close_button")) {
                Icon(Icons.Default.Close, contentDescription = "Close Search Bar", modifier = Modifier.size(16.dp))
            }
        }
    }
}

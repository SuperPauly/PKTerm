package com.example.feature.terminal

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.kitty.TerminalBuffer

private const val NAV_BACKGROUND = 0xDD181B24
private const val NAV_TINT = 0xFF38BDF8
private const val NAV_CORNER_DP = 16
private const val NAV_ELEVATION_DP = 4
private const val NAV_BUTTON_DP = 36
private const val NAV_ICON_DP = 18

/** Floating previous/next OSC 133 prompt navigation pill. */
@Composable
internal fun TerminalPromptNavPill(
    buffer: TerminalBuffer,
    promptMarks: List<Long>,
    modifier: Modifier = Modifier,
) {
    fun topAbs() = (buffer.totalScrolledRows - buffer.scrollOffset).coerceAtLeast(0L)
    Surface(
        color = Color(NAV_BACKGROUND),
        shape = RoundedCornerShape(NAV_CORNER_DP.dp),
        shadowElevation = NAV_ELEVATION_DP.dp,
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PromptNavButton(Icons.Default.KeyboardArrowUp, "Previous Command Prompt (OSC 133)", "jump_prev_prompt_button") {
                previousPromptMark(promptMarks, topAbs())?.let { buffer.scrollToAbsoluteRow(it.toInt()) }
            }
            PromptNavButton(Icons.Default.KeyboardArrowDown, "Next Command Prompt (OSC 133)", "jump_next_prompt_button") {
                val next = nextPromptMark(promptMarks, topAbs())
                if (next != null) {
                    buffer.scrollToAbsoluteRow(next.toInt())
                } else {
                    buffer.scrollOffset = 0
                    buffer.markAllDirty()
                }
            }
        }
    }
}

@Composable
private fun PromptNavButton(icon: ImageVector, description: String, tag: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(NAV_BUTTON_DP.dp).testTag(tag)) {
        Icon(icon, contentDescription = description, tint = Color(NAV_TINT), modifier = Modifier.size(NAV_ICON_DP.dp))
    }
}

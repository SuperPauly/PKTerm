package com.example.feature.terminal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.terminal.TerminalSelectionRange
import com.example.kitty.TerminalBuffer
import com.example.ui.components.TerminalSelectionController

private const val PILL_BACKGROUND = 0xEE181B24
private const val PILL_CORNER_DP = 20
private const val PILL_ELEVATION_DP = 6
private const val PILL_H_PADDING_DP = 10
private const val PILL_V_PADDING_DP = 4
private const val PILL_SPACING_DP = 4
private const val PILL_ICON_DP = 16
private const val PILL_CLEAR_BUTTON_DP = 32
private const val PILL_LABEL_SP = 12
private const val CLIPBOARD_LABEL = "VT-Neo Selection"

/** On-canvas Copy / Share / Clear pill for the current selection. */
@Composable
internal fun TerminalSelectionPill(
    buffer: TerminalBuffer,
    selection: TerminalSelectionRange,
    platform: TerminalPlatform,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color(PILL_BACKGROUND),
        shape = RoundedCornerShape(PILL_CORNER_DP.dp),
        shadowElevation = PILL_ELEVATION_DP.dp,
        modifier = modifier.testTag("canvas_selection_action_bar"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PILL_SPACING_DP.dp),
            modifier = Modifier.padding(horizontal = PILL_H_PADDING_DP.dp, vertical = PILL_V_PADDING_DP.dp),
        ) {
            SelectionTextButton(Icons.Default.ContentCopy, "Copy selection", "Copy", "selection_bar_copy_button") {
                val text = TerminalSelectionController.extractSelectedText(buffer, selection)
                if (text.isNotEmpty()) {
                    platform.setClipboardText(CLIPBOARD_LABEL, text)
                    platform.showToast("Copied selection")
                }
                onClear()
            }
            SelectionTextButton(Icons.Default.Share, "Share selection", "Share", "selection_bar_share_button") {
                val text = TerminalSelectionController.extractSelectedText(buffer, selection)
                if (text.isNotEmpty()) platform.shareText(text, "Share terminal selection")
                onClear()
            }
            IconButton(
                onClick = onClear,
                modifier = Modifier.size(PILL_CLEAR_BUTTON_DP.dp).testTag("selection_bar_clear_button"),
            ) {
                Icon(Icons.Default.Close, contentDescription = "Clear selection", modifier = Modifier.size(PILL_ICON_DP.dp))
            }
        }
    }
}

@Composable
private fun SelectionTextButton(
    icon: ImageVector,
    description: String,
    label: String,
    tag: String,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(PILL_ICON_DP.dp))
        Spacer(modifier = Modifier.width(PILL_SPACING_DP.dp))
        Text(label, fontSize = PILL_LABEL_SP.sp)
    }
}

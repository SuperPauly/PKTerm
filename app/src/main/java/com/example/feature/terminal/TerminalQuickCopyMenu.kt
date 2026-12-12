package com.example.feature.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.terminal.TerminalSelectionRange
import com.example.data.ssh.SessionTab
import com.example.kitty.ExtractionOptions
import com.example.kitty.ExtractionScope
import com.example.kitty.TerminalTextExtractor
import com.example.ui.components.TerminalSelectionController

private const val LAST_LINE_WINDOW = 15

/** One-tap Quick Copy toolbar button with its dropdown of copy scopes. */
@Composable
internal fun TerminalQuickCopyMenu(
    activeTab: SessionTab?,
    selectionRange: TerminalSelectionRange?,
    onSelectionChange: (TerminalSelectionRange?) -> Unit,
    onCopy: (label: String, text: String) -> Unit,
    onOpenAdvancedCopy: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val hasSelection = selectionRange != null
    Box {
        Surface(
            onClick = { expanded = true },
            color = if (hasSelection) ToolbarGreen.copy(alpha = 0.24f) else MaterialTheme.colorScheme.surfaceContainerHighest,
            border = if (hasSelection) BorderStroke(1.dp, ToolbarGreen) else null,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .height(26.dp)
                .testTag("quick_copy_toolbar_button")
        ) {
            val tint = if (hasSelection) ToolbarGreen else MaterialTheme.colorScheme.onSurface
            Row(
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Quick Copy Output",
                    tint = tint,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = if (hasSelection) "Copy Sel" else "Copy",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tint
                )
            }
        }

        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            val close = { expanded = false }
            if (selectionRange != null && activeTab != null) {
                QuickCopyItem("Copy Active Selection", Icons.Default.ContentCopy, "quick_copy_active_selection", FontWeight.Bold) {
                    close()
                    val selectedText = TerminalSelectionController.extractSelectedText(activeTab.buffer, selectionRange)
                    onCopy("Selection", selectedText)
                    onSelectionChange(null)
                }
            }
            QuickCopyItem("Copy Last Command Output", Icons.Default.Terminal, "quick_copy_last_command_output", FontWeight.SemiBold) {
                close()
                activeTab?.let { tab ->
                    val lastCmdOut = tab.extract(ExtractionScope.LastCommandOutput)
                        .ifBlank { tab.extract(ExtractionScope.VisibleScreen) }
                    onCopy("Last Output", lastCmdOut)
                }
            }
            QuickCopyItem("Copy Last Non-Empty Line", Icons.Default.ContentCopy, "quick_copy_last_line") {
                close()
                activeTab?.let { tab ->
                    val lastLine = tab.extract(ExtractionScope.LastNLines(LAST_LINE_WINDOW))
                        .lines().lastOrNull { it.isNotBlank() }.orEmpty()
                    onCopy("Last Line", lastLine)
                }
            }
            QuickCopyItem("Copy Visible Screen", Icons.Default.SelectAll, "quick_copy_visible_screen") {
                close()
                activeTab?.let { tab -> onCopy("Visible Screen", tab.extract(ExtractionScope.VisibleScreen)) }
            }
            QuickCopyItem("Select & Auto-Copy Cursor Line", Icons.Default.ContentCopy, "quick_copy_cursor_line") {
                close()
                activeTab?.let { tab ->
                    val targetRow = tab.buffer.cursorRow.coerceIn(0, (tab.buffer.rows - 1).coerceAtLeast(0))
                    val lineSel = TerminalSelectionController.selectLineAt(tab.buffer, targetRow)
                    onSelectionChange(lineSel)
                    onCopy("Cursor Line", TerminalSelectionController.extractSelectedText(tab.buffer, lineSel))
                }
            }
            QuickCopyItem("Advanced Copy & Command Blocks...", Icons.Default.Description, "quick_copy_open_sheet") {
                close()
                onOpenAdvancedCopy()
            }
        }
    }
}

@Composable
private fun QuickCopyItem(
    label: String,
    icon: ImageVector,
    tag: String,
    weight: FontWeight? = null,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label, fontWeight = weight) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
        onClick = onClick,
        modifier = Modifier.testTag(tag)
    )
}

private fun SessionTab.extract(scope: ExtractionScope): String = TerminalTextExtractor.extractText(
    buffer = buffer,
    scope = scope,
    options = ExtractionOptions(joinSoftWrappedRows = true, trimTrailingWhitespace = true)
)

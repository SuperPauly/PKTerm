package com.example.feature.terminal

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight

/** Callbacks for the stationary long-press context menu. The menu dismisses itself before each one runs. */
internal class TerminalContextMenuActions(
    val onCopyOutput: () -> Unit,
    val onPaste: () -> Unit,
    val onSelectOnScreen: () -> Unit,
    val onSearchScrollback: () -> Unit,
)

/** Stationary long-press context menu: copy output, paste, select on screen, search scrollback. */
@Composable
internal fun TerminalContextMenu(
    expanded: Boolean,
    bracketedPaste: Boolean,
    onDismiss: () -> Unit,
    actions: TerminalContextMenuActions,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        ContextMenuItem("Copy output...", Icons.Default.ContentCopy, "context_menu_copy_output", bold = true) {
            onDismiss()
            actions.onCopyOutput()
        }
        ContextMenuItem(
            if (bracketedPaste) "Paste (Bracketed 2004)" else "Paste",
            Icons.Default.ContentPaste,
            "context_menu_paste"
        ) {
            onDismiss()
            actions.onPaste()
        }
        ContextMenuItem("Select on screen", Icons.Default.SelectAll, "context_menu_select_on_screen") {
            onDismiss()
            actions.onSelectOnScreen()
        }
        ContextMenuItem("Search scrollback", Icons.Default.Search, "context_menu_search_scrollback") {
            onDismiss()
            actions.onSearchScrollback()
        }
    }
}

@Composable
private fun ContextMenuItem(
    label: String,
    icon: ImageVector,
    tag: String,
    bold: Boolean = false,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label, fontWeight = if (bold) FontWeight.SemiBold else null) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        onClick = onClick,
        modifier = Modifier.testTag(tag)
    )
}

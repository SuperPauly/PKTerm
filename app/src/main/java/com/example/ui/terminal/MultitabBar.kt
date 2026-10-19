package com.example.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ssh.SessionTab
import com.example.data.ssh.SshConnectionStatus

@Composable
fun MultitabBar(
    tabs: List<SessionTab>,
    activeTabId: String,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onAddTab: () -> Unit,
    onOpenMenu: () -> Unit,
    onOpenThemeSelector: (String) -> Unit,
    onRenameTab: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(scrollState),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (tab in tabs) {
                    val isActive = tab.id == activeTabId
                    TabItem(
                        tab = tab,
                        isActive = isActive,
                        onSelect = { onSelectTab(tab.id) },
                        onClose = { onCloseTab(tab.id) },
                        onOpenTheme = { onOpenThemeSelector(tab.id) },
                        onRename = { onRenameTab(tab.id) }
                    )
                }
            }

            // New Tab button
            IconButton(
                onClick = onAddTab,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "New Tab",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Menu button inline with tabs at top
            IconButton(
                onClick = onOpenMenu,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "Open Menu",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun TabItem(
    tab: SessionTab,
    isActive: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onOpenTheme: () -> Unit,
    onRename: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val bgColor = if (isActive) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f)
    }

    val textColor = if (isActive) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val statusDotColor = when (tab.status) {
        SshConnectionStatus.CONNECTED -> Color(0xFF10B981) // Green
        SshConnectionStatus.CONNECTING -> Color(0xFFF59E0B) // Amber
        SshConnectionStatus.ERROR -> Color(0xFFEF4444) // Red
        else -> Color(0xFF6B7280) // Grey
    }

    Surface(
        onClick = onSelect,
        color = bgColor,
        shape = RoundedCornerShape(8.dp),
        shadowElevation = if (isActive) 2.dp else 0.dp,
        modifier = Modifier
            .height(34.dp)
            .widthIn(min = 100.dp, max = 180.dp)
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Status dot
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(statusDotColor)
            )

            // Title
            Text(
                text = tab.title,
                color = textColor,
                fontSize = 12.sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            // Unread activity badge
            if (tab.hasUnreadOutput && !isActive) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }

            // Options menu button
            Box {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Tab options",
                    tint = textColor.copy(alpha = 0.6f),
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { menuExpanded = true }
                )

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Rainglow Theme (${tab.theme.name})") },
                        leadingIcon = { Icon(Icons.Default.Palette, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onOpenTheme()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Rename Tab") },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Close Tab") },
                        leadingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onClose()
                        }
                    )
                }
            }

            // Close (x)
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Close Tab",
                tint = textColor.copy(alpha = 0.7f),
                modifier = Modifier
                    .size(16.dp)
                    .clickable { onClose() }
            )
        }
    }
}

package com.example.ui.terminal

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.AppDatabase
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SessionTab
import com.example.data.ssh.SshConnectionStatus
import com.example.ui.components.ThemeSelectorSheet
import kotlinx.coroutines.launch

/**
 * TabbedSessionManager: Native Compose component that manages multi-tab SSH connections,
 * enabling seamless switching, live overview previews, tab reordering, renaming, cloning,
 * and quick connection creation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabbedSessionManager(
    sessionManager: SessionManager,
    database: AppDatabase? = null,
    onOpenMenu: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onNavigateToSavedSessions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tabs by sessionManager.tabs.collectAsState()
    val activeTabId by sessionManager.activeTabId.collectAsState()

    var showOverviewSheet by remember { mutableStateOf(false) }
    var showQuickConnectSheet by remember { mutableStateOf(false) }
    var tabToRename by remember { mutableStateOf<SessionTab?>(null) }
    var renameInputText by remember { mutableStateOf("") }
    var tabToSelectTheme by remember { mutableStateOf<SessionTab?>(null) }

    TabbedSessionBar(
        tabs = tabs,
        activeTabId = activeTabId,
        onSelectTab = { sessionManager.selectTab(it) },
        onCloseTab = { sessionManager.closeTab(it) },
        onAddTab = {
            if (database != null) {
                showQuickConnectSheet = true
            } else {
                onNavigateToSavedSessions()
            }
        },
        onOpenOverview = { showOverviewSheet = true },
        onOpenMenu = onOpenMenu,
        onOpenSettings = onOpenSettings,
        onDuplicateTab = { tabId -> sessionManager.duplicateTab(tabId) },
        onRenameTab = { tab ->
            tabToRename = tab
            renameInputText = tab.title
        },
        onMoveTab = { fromIndex, toIndex -> sessionManager.moveTab(fromIndex, toIndex) },
        onOpenThemeSelector = { tab -> tabToSelectTheme = tab },
        modifier = modifier
    )

    // Full Tab Overview & Switcher Modal Sheet
    if (showOverviewSheet) {
        TabOverviewSheet(
            tabs = tabs,
            activeTabId = activeTabId,
            onSelectTab = {
                sessionManager.selectTab(it)
                showOverviewSheet = false
            },
            onCloseTab = { sessionManager.closeTab(it) },
            onDuplicateTab = { sessionManager.duplicateTab(it) },
            onOpenTheme = { tab ->
                tabToSelectTheme = tab
                showOverviewSheet = false
            },
            onRenameTab = { tab ->
                tabToRename = tab
                renameInputText = tab.title
                showOverviewSheet = false
            },
            onNewTab = {
                showOverviewSheet = false
                showQuickConnectSheet = true
            },
            onDismiss = { showOverviewSheet = false }
        )
    }

    // Quick Connect / Saved Session Selector Sheet
    if (showQuickConnectSheet && database != null) {
        QuickConnectSheet(
            database = database,
            sessionManager = sessionManager,
            onConnected = { showQuickConnectSheet = false },
            onDismiss = { showQuickConnectSheet = false },
            onManageSessions = {
                showQuickConnectSheet = false
                onNavigateToSavedSessions()
            }
        )
    }

    // Tab Rename Dialog
    tabToRename?.let { tab ->
        AlertDialog(
            onDismissRequest = { tabToRename = null },
            title = { Text("Rename Tab", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        text = "Customize the tab label for quick reference:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = renameInputText,
                        onValueChange = { renameInputText = it },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().testTag("rename_tab_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (renameInputText.isNotBlank()) {
                            sessionManager.renameTab(tab.id, renameInputText.trim())
                        }
                        tabToRename = null
                    },
                    modifier = Modifier.testTag("confirm_rename_tab_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { tabToRename = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Rainglow Theme Selector Modal Sheet for Active Tab
    tabToSelectTheme?.let { tab ->
        ThemeSelectorSheet(
            currentTheme = tab.theme,
            onSelectTheme = { selectedTheme ->
                sessionManager.setTabTheme(tab.id, selectedTheme)
                tabToSelectTheme = null
            },
            onDismiss = { tabToSelectTheme = null }
        )
    }
}

/**
 * Top bar displaying horizontally scrollable session tabs with active highlighting,
 * status dots, unread badges, and quick controls.
 */
@Composable
fun TabbedSessionBar(
    tabs: List<SessionTab>,
    activeTabId: String,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onAddTab: () -> Unit,
    onOpenOverview: () -> Unit,
    onOpenMenu: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onDuplicateTab: (String) -> Unit,
    onRenameTab: (SessionTab) -> Unit,
    onMoveTab: (Int, Int) -> Unit,
    onOpenThemeSelector: (SessionTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .testTag("tabbed_session_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Scrollable row of session tabs
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(scrollState),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { index, tab ->
                    val isActive = tab.id == activeTabId
                    SessionTabItem(
                        tab = tab,
                        index = index,
                        totalTabs = tabs.size,
                        isActive = isActive,
                        onSelect = { onSelectTab(tab.id) },
                        onClose = { onCloseTab(tab.id) },
                        onDuplicate = { onDuplicateTab(tab.id) },
                        onRename = { onRenameTab(tab) },
                        onMoveLeft = { if (index > 0) onMoveTab(index, index - 1) },
                        onMoveRight = { if (index < tabs.size - 1) onMoveTab(index, index + 1) },
                        onOpenTheme = { onOpenThemeSelector(tab) }
                    )
                }
            }

            // Tab Overview Switcher (with active tab count badge)
            BadgedBox(
                badge = {
                    if (tabs.size > 1) {
                        Badge(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            Text(tabs.size.toString(), fontSize = 10.sp)
                        }
                    }
                }
            ) {
                IconButton(
                    onClick = onOpenOverview,
                    modifier = Modifier.size(32.dp).testTag("tab_overview_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Dashboard,
                        contentDescription = "Switch Sessions (${tabs.size})",
                        tint = if (tabs.size > 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(2.dp))

            // Add Tab button
            IconButton(
                onClick = onAddTab,
                modifier = Modifier.size(32.dp).testTag("add_tab_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "New Session Tab",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Settings button inline
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(32.dp).testTag("terminal_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Open Settings",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            // Hub Menu button inline
            IconButton(
                onClick = onOpenMenu,
                modifier = Modifier.size(32.dp).testTag("terminal_menu_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "Open App Hub",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * Individual tab item in the tab bar with status dot, unread badge, theme bar, and context menu.
 */
@Composable
private fun SessionTabItem(
    tab: SessionTab,
    index: Int,
    totalTabs: Int,
    isActive: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onDuplicate: () -> Unit,
    onRename: () -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onOpenTheme: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    // Pulsing animation for connecting status
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(600),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    val (statusColor, statusAlpha) = when (tab.status) {
        SshConnectionStatus.CONNECTED -> Color(0xFF10B981) to 1.0f
        SshConnectionStatus.CONNECTING -> Color(0xFFF59E0B) to pulseAlpha
        SshConnectionStatus.ERROR -> Color(0xFFEF4444) to 1.0f
        else -> Color(0xFF9CA3AF) to 0.7f
    }

    val animatedBgColor by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                alpha = 0.5f
            )
        },
        label = "tab_bg"
    )

    Surface(
        onClick = onSelect,
        color = animatedBgColor,
        shape = RoundedCornerShape(8.dp),
        shadowElevation = if (isActive) 2.dp else 0.dp,
        border = if (isActive) {
            androidx.compose.foundation.BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            )
        } else {
            null
        },
        modifier = Modifier
            .height(34.dp)
            .widthIn(min = 120.dp, max = 200.dp)
            .testTag("tab_item_${tab.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Theme accent pill
            Box(
                modifier = Modifier
                    .size(width = 4.dp, height = 18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(tab.theme.ansiCyan)
            )

            Spacer(modifier = Modifier.width(6.dp))

            // Status dot
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .alpha(statusAlpha)
                    .clip(CircleShape)
                    .background(statusColor)
            )

            Spacer(modifier = Modifier.width(6.dp))

            // Tab Title and host info (tight line height & zero font padding so 2nd line never overflows)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 1.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp, Alignment.CenterVertically)
            ) {
                Text(
                    text = tab.title,
                    color = if (isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.5.sp,
                    lineHeight = 11.sp,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(
                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                    )
                )
                tab.host?.let { host ->
                    Text(
                        text = "${host.username}@${host.host}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        fontSize = 8.sp,
                        lineHeight = 8.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = androidx.compose.ui.text.TextStyle(
                            platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }
            }

            // Unread activity badge
            if (tab.hasUnreadOutput && !isActive) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF3B82F6))
                )
            }

            // Context menu anchor button
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(22.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Tab options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Rename Tab") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Duplicate Tab") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDuplicate()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Theme: ${tab.theme.name}") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Palette,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenTheme()
                        }
                    )
                    if (index > 0) {
                        DropdownMenuItem(
                            text = { Text("Move Left") },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onMoveLeft()
                            }
                        )
                    }
                    if (index < totalTabs - 1) {
                        DropdownMenuItem(
                            text = { Text("Move Right") },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onMoveRight()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Close Tab", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onClose()
                        }
                    )
                }
            }

            // Close tab button
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(20.dp).testTag("close_tab_${tab.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close tab",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

/**
 * Tab Overview Modal Sheet: Displays all open SSH tabs in an interactive list with
 * live buffer snippet preview, server details, latency, and 1-tap seamless switching.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabOverviewSheet(
    tabs: List<SessionTab>,
    activeTabId: String,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onDuplicateTab: (String) -> Unit,
    onOpenTheme: (SessionTab) -> Unit,
    onRenameTab: (SessionTab) -> Unit,
    onNewTab: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }

    val filteredTabs = remember(tabs, searchQuery) {
        if (searchQuery.isBlank()) {
            tabs
        } else {
            tabs.filter {
                it.title.contains(searchQuery, ignoreCase = true) ||
                    it.host?.host?.contains(searchQuery, ignoreCase = true) == true ||
                    it.host?.username?.contains(searchQuery, ignoreCase = true) == true
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Active SSH Sessions (${tabs.size})",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Seamlessly switch between running terminal connections",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row {
                    Button(
                        onClick = onNewTab,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(34.dp).testTag("overview_new_session_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("New Session", fontSize = 12.sp)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Search filter if more than 3 tabs
            if (tabs.size > 3) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Filter sessions by host or label...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Tab Cards
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().height(380.dp)
            ) {
                itemsIndexed(filteredTabs, key = { _, tab -> tab.id }) { _, tab ->
                    val isActive = tab.id == activeTabId
                    SessionOverviewCard(
                        tab = tab,
                        isActive = isActive,
                        onSelect = { onSelectTab(tab.id) },
                        onClose = { onCloseTab(tab.id) },
                        onDuplicate = { onDuplicateTab(tab.id) },
                        onOpenTheme = { onOpenTheme(tab) },
                        onRename = { onRenameTab(tab) }
                    )
                }
            }
        }
    }
}

/**
 * Card inside TabOverviewSheet showing live buffer preview, status pill, and quick actions.
 */
@Composable
private fun SessionOverviewCard(
    tab: SessionTab,
    isActive: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onDuplicate: () -> Unit,
    onOpenTheme: () -> Unit,
    onRename: () -> Unit
) {
    val statusColor = when (tab.status) {
        SshConnectionStatus.CONNECTED -> Color(0xFF10B981)
        SshConnectionStatus.CONNECTING -> Color(0xFFF59E0B)
        SshConnectionStatus.ERROR -> Color(0xFFEF4444)
        else -> Color(0xFF9CA3AF)
    }

    // Extract last 3 visible non-empty lines from buffer for preview
    val previewSnippet = remember(tab.buffer.dirtyRows.size) {
        val snippetLines = mutableListOf<String>()
        for (r in (tab.buffer.rows - 1) downTo 0) {
            val line = tab.buffer.getVisibleRow(r).map { it.char }.joinToString("").trimEnd()
            if (line.isNotEmpty()) {
                snippetLines.add(0, line)
                if (snippetLines.size >= 3) break
            }
        }
        if (snippetLines.isEmpty()) {
            "Terminal ready. (No output buffered)"
        } else {
            snippetLines.joinToString("\n")
        }
    }

    Card(
        onClick = onSelect,
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surfaceContainer
        ),
        border = if (isActive) {
            androidx.compose.foundation.BorderStroke(
                2.dp,
                MaterialTheme.colorScheme.primary
            )
        } else {
            androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = tab.title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isActive) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "ACTIVE",
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onDuplicate, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = "Duplicate tab",
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    IconButton(onClick = onRename, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Rename tab", modifier = Modifier.size(15.dp))
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Close tab",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Subtitle: Host, Theme, and Stats
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tab.host?.let { "${it.username}@${it.host}:${it.port}" } ?: "Disconnected session",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    onClick = onOpenTheme,
                    color = tab.theme.background,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = tab.theme.name,
                        color = tab.theme.foreground,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Mini Terminal Preview Canvas
            Surface(
                color = tab.theme.background,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = previewSnippet,
                    color = tab.theme.foreground,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(8.dp)
                )
            }
        }
    }
}

/**
 * Quick Connect Modal Sheet: Quickly connect to a Saved Session profile from within
 * the terminal to open a new tab immediately.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickConnectSheet(
    database: AppDatabase,
    sessionManager: SessionManager,
    onConnected: () -> Unit,
    onDismiss: () -> Unit,
    onManageSessions: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val savedSessions by database.savedSessionDao().getAllSessions().collectAsState(initial = emptyList())
    val keys by database.sshKeyDao().getAllKeys().collectAsState(initial = emptyList())

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("New Session Tab", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "Select a saved profile to open in a new tab",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (savedSessions.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No saved connection profiles yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(onClick = onManageSessions) {
                            Text("Create Session Profile")
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().height(320.dp)
                ) {
                    items(savedSessions.size) { i ->
                        val session = savedSessions[i]
                        val associatedKey = keys.find { it.id == session.privateKeyId }

                        Surface(
                            onClick = {
                                scope.launch {
                                    val privKey = if (associatedKey != null) {
                                        com.example.data.security.KeystoreManager.decrypt(
                                            associatedKey.encryptedPrivateKey
                                        )
                                    } else {
                                        null
                                    }

                                    sessionManager.connectToHost(
                                        host = session.toSshHost(),
                                        privateKeyPem = privKey,
                                        publicKeyOpenSsh = associatedKey?.publicKey
                                    )
                                    onConnected()
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.Lan,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(session.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Text(
                                            "${session.username}@${session.host}:${session.port}",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val privKey = if (associatedKey != null) {
                                                com.example.data.security.KeystoreManager.decrypt(
                                                    associatedKey.encryptedPrivateKey
                                                )
                                            } else {
                                                null
                                            }

                                            sessionManager.connectToHost(
                                                host = session.toSshHost(),
                                                privateKeyPem = privKey,
                                                publicKeyOpenSsh = associatedKey?.publicKey
                                            )
                                            onConnected()
                                        }
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text("Open Tab", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = onManageSessions,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Manage & Add Connection Profiles")
                }
            }
        }
    }
}

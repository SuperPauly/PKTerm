package com.example.ui.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.AppDatabase
import com.example.data.model.SavedSessionEntity
import com.example.data.model.SshAuthType
import com.example.data.repository.SavedSessionRepository
import com.example.data.security.KeystoreManager
import com.example.data.ssh.SessionManager
import com.example.theme.RainglowThemes
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SavedSessionsScreen(
    database: AppDatabase,
    sessionManager: SessionManager,
    onSessionConnected: () -> Unit,
    onOpenSftp: () -> Unit,
    onOpenKnownHosts: () -> Unit,
    onOpenMenu: () -> Unit = {},
    onOpenKeys: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val repository = remember {
        SavedSessionRepository(
            sessionDao = database.savedSessionDao(),
            keyDao = database.sshKeyDao(),
            hostDao = database.sshHostDao()
        )
    }
    val viewModel = remember { SavedSessionsViewModel(repository) }
    val uiState by viewModel.uiState.collectAsState()
    val activeTabs by sessionManager.tabs.collectAsState()

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { viewModel.openCreateSession() },
                containerColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("add_saved_session_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Saved Session")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onOpenMenu,
                        modifier = Modifier.testTag("saved_sessions_menu_button")
                    ) {
                        Icon(Icons.Default.Menu, contentDescription = "Menu & Hub")
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Column {
                        Text(
                            text = "Saved Sessions",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${uiState.sessions.size} connection profiles stored in Room",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onOpenKeys,
                        modifier = Modifier.testTag("saved_sessions_keys_button")
                    ) {
                        Icon(
                            Icons.Default.Key,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Keys", fontSize = 12.sp)
                    }

                    OutlinedButton(
                        onClick = onOpenKnownHosts,
                        modifier = Modifier.testTag("view_known_hosts_button")
                    ) {
                        Icon(
                            Icons.Default.Security,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Hosts", fontSize = 12.sp)
                    }

                    Button(
                        onClick = { viewModel.openCreateSession() },
                        modifier = Modifier.testTag("new_session_header_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("New", fontSize = 12.sp)
                    }
                }
            }

            // Active SSH Sessions Quick-Resume Banner
            if (activeTabs.isNotEmpty()) {
                Surface(
                    onClick = onSessionConnected,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().testTag("active_sessions_resume_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF10B981))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "${activeTabs.size} Active SSH Session(s) Running",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "Active tab: ${sessionManager.getActiveTab()?.title ?: activeTabs.first().title}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        }
                        Button(
                            onClick = onSessionConnected,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Resume", fontSize = 11.sp)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            // Search Bar
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = { viewModel.setSearchQuery(it) },
                placeholder = { Text("Search by session name, IP, user, group...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setSearchQuery("") }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("saved_sessions_search_input")
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Filter Chips: All, Favorites, Dynamic Groups
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    FilterChip(
                        selected = uiState.selectedGroup == null && !uiState.favoritesOnly,
                        onClick = {
                            viewModel.setSelectedGroup(null)
                            if (uiState.favoritesOnly) viewModel.toggleFavoritesOnly()
                        },
                        label = { Text("All (${uiState.sessions.size})") },
                        modifier = Modifier.testTag("filter_all_sessions_chip")
                    )
                }

                item {
                    FilterChip(
                        selected = uiState.favoritesOnly,
                        onClick = { viewModel.toggleFavoritesOnly() },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = if (uiState.favoritesOnly) Color(0xFFF59E0B) else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Favorites")
                            }
                        },
                        modifier = Modifier.testTag("filter_favorites_chip")
                    )
                }

                items(uiState.groups) { group ->
                    FilterChip(
                        selected = uiState.selectedGroup.equals(group, ignoreCase = true),
                        onClick = {
                            if (uiState.selectedGroup.equals(group, ignoreCase = true)) {
                                viewModel.setSelectedGroup(null)
                            } else {
                                viewModel.setSelectedGroup(group)
                            }
                        },
                        label = { Text(group) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Content List or Empty State
            if (uiState.filteredSessions.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Terminal,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = if (uiState.sessions.isEmpty()) "No saved sessions yet" else "No matching sessions found",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (uiState.sessions.isEmpty()) {
                                "Save connection profiles with hostnames, ports, and associated private keys for 1-tap SSH connections."
                            } else {
                                "Try clearing your search query or group filter to view other profiles."
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        if (uiState.sessions.isEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = onOpenKeys,
                                    modifier = Modifier.testTag("empty_state_create_key_button")
                                ) {
                                    Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Create Client Key")
                                }
                                Button(
                                    onClick = { viewModel.openCreateSession() },
                                    modifier = Modifier.testTag("create_first_session_button")
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("New Connection")
                                }
                            }
                        } else {
                            OutlinedButton(onClick = {
                                viewModel.setSearchQuery("")
                                viewModel.setSelectedGroup(null)
                            }) {
                                Text("Reset Filters")
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    items(uiState.filteredSessions, key = { it.id }) { session ->
                        val associatedKey = uiState.availableKeys.find { it.id == session.privateKeyId }
                        SessionCard(
                            session = session,
                            associatedKeyName = associatedKey?.name ?: session.privateKeyAlias,
                            associatedKeyType = associatedKey?.keyType,
                            onConnect = {
                                viewModel.updateLastConnected(session.id)
                                scope.launch {
                                    val privKey = if (associatedKey != null) {
                                        KeystoreManager.decrypt(associatedKey.encryptedPrivateKey)
                                    } else null

                                    sessionManager.connectToHost(
                                        host = session.toSshHost(),
                                        privateKeyPem = privKey,
                                        publicKeyOpenSsh = associatedKey?.publicKey
                                    )
                                    onSessionConnected()
                                }
                            },
                            onOpenSftp = onOpenSftp,
                            onToggleFavorite = { viewModel.toggleFavorite(session) },
                            onEdit = { viewModel.openEditSession(session) },
                            onClone = { viewModel.cloneSession(session) },
                            onDelete = { viewModel.confirmDelete(session) }
                        )
                    }
                }
            }
        }
    }

    // Edit/Create Session Dialog
    if (uiState.showEditDialog) {
        EditSessionDialog(
            initialSession = uiState.editingSession,
            availableKeys = uiState.availableKeys,
            isTestingConnection = uiState.isTestingConnection,
            testMessage = uiState.testConnectionMessage,
            onTestConnection = { host, port ->
                viewModel.testConnection(host, port)
            },
            onSave = { updatedSession ->
                viewModel.saveSession(updatedSession)
            },
            onDismiss = { viewModel.dismissEditSession() }
        )
    }

    // Delete Confirmation Dialog
    uiState.sessionToDelete?.let { session ->
        AlertDialog(
            onDismissRequest = { viewModel.cancelDelete() },
            icon = {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Delete Saved Session?") },
            text = {
                Text("Are you sure you want to delete profile \"${session.name}\" (${session.username}@${session.host})? This action cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.executeDelete() },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.testTag("confirm_delete_session_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelDelete() }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SessionCard(
    session: SavedSessionEntity,
    associatedKeyName: String?,
    associatedKeyType: String?,
    onConnect: () -> Unit,
    onOpenSftp: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit,
    onClone: () -> Unit,
    onDelete: () -> Unit
) {
    val accentColor = try {
        Color(android.graphics.Color.parseColor(session.colorHex))
    } catch (_: Exception) {
        MaterialTheme.colorScheme.primary
    }
    val theme = RainglowThemes.getThemeById(session.defaultThemeId)
    val dateFormat = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("session_card_${session.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Top Row: Accent Dot, Name, Group Tag, and Favorite/Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = session.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = session.groupTag,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("toggle_favorite_${session.id}")
                    ) {
                        Icon(
                            imageVector = if (session.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Toggle Favorite",
                            tint = if (session.isFavorite) Color(0xFFEF4444) else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onClone,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("clone_session_${session.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Clone Session",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("edit_session_${session.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit Session",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("delete_session_${session.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete Session",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Address Row: username@host:port
            Text(
                text = "${session.username}@${session.host}:${session.port}",
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Middle Badges: Authentication details & Startup command
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Auth badge
                Surface(
                    color = if (session.authType == SshAuthType.PRIVATE_KEY) {
                        Color(0xFF10B981).copy(alpha = 0.12f)
                    } else {
                        Color(0xFF3B82F6).copy(alpha = 0.12f)
                    },
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = if (session.authType == SshAuthType.PRIVATE_KEY) Icons.Default.Key else Icons.Default.Lock,
                            contentDescription = null,
                            tint = if (session.authType == SshAuthType.PRIVATE_KEY) Color(0xFF10B981) else Color(0xFF3B82F6),
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (session.authType == SshAuthType.PRIVATE_KEY) {
                                if (associatedKeyName != null) {
                                    "Key: $associatedKeyName" + (associatedKeyType?.let { " ($it)" } ?: "")
                                } else "Private Key (Hardware Encrypted)"
                            } else "Password Auth",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (session.authType == SshAuthType.PRIVATE_KEY) Color(0xFF10B981) else Color(0xFF3B82F6)
                        )
                    }
                }

                // Theme badge
                Surface(
                    color = theme.background,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = theme.name,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.foreground,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }

                if (session.startupCommand.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "> ${session.startupCommand}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Bottom Action Row: Last connected info & Quick Connect
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (session.lastConnectedAt > 0L) {
                        "Last: ${dateFormat.format(Date(session.lastConnectedAt))}"
                    } else "Never connected",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.outline
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onOpenSftp,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .height(34.dp)
                            .testTag("sftp_session_button_${session.id}")
                    ) {
                        Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("SFTP", fontSize = 11.sp)
                    }

                    Button(
                        onClick = onConnect,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .height(34.dp)
                            .testTag("connect_session_button_${session.id}")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Connect", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

package com.example.ui.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.testTag
import com.example.data.db.AppDatabase
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SshConnectionStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppMenuScreen(
    sessionManager: SessionManager,
    database: AppDatabase? = null,
    onReturnToTerminal: () -> Unit,
    onNavigateToSftp: () -> Unit,
    onNavigateToSavedSessions: () -> Unit,
    onNavigateToServers: () -> Unit,
    onNavigateToKeys: () -> Unit,
    onCreateClientKey: (() -> Unit)? = null,
    onImportClientKey: (() -> Unit)? = null,
    onNavigateToMacros: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToEditor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTab = sessionManager.getActiveTab()
    val keys by database?.sshKeyDao()?.getAllKeys()?.collectAsState(initial = emptyList())
        ?: remember { mutableStateOf(emptyList<com.example.data.model.SshKeyEntity>()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("KittySSH Menu & Hub", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("Remote sessions & management tools", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onReturnToTerminal) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Return to Terminal")
                    }
                },
                actions = {
                    Button(
                        onClick = onReturnToTerminal,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.padding(end = 8.dp).height(36.dp)
                    ) {
                        Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Terminal", fontSize = 12.sp)
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .pointerInput(Unit) {
                    // Swiping right returns to terminal
                    detectHorizontalDragGestures { _, dragAmount ->
                        if (dragAmount > 30) {
                            onReturnToTerminal()
                        }
                    }
                }
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Active Session Quick Card
            activeTab?.let { tab ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (tab.status == SshConnectionStatus.CONNECTED) Color(0xFF10B981) else Color(0xFFF59E0B))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Active Session: ${tab.title}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "Theme: ${tab.theme.name} • Protocol v0.49.2",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        }

                        Button(
                            onClick = onReturnToTerminal,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("Resume", fontSize = 12.sp)
                        }
                    }
                }
            }

            // Client SSH Keys Quick-Action Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("menu_client_keys_card")
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.Key,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Client SSH Keys",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = "${keys.size} key(s) configured • Hardware Keystore AES-256",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Surface(
                            color = Color(0xFF10B981).copy(alpha = 0.15f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "Hardware TEE",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF10B981),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Generate or import encrypted client keys for passwordless server authentication before connecting.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (onCreateClientKey != null) {
                                    onCreateClientKey()
                                } else {
                                    onNavigateToKeys()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("menu_create_client_key_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Create Key", fontSize = 12.sp)
                        }

                        OutlinedButton(
                            onClick = {
                                if (onImportClientKey != null) {
                                    onImportClientKey()
                                } else {
                                    onNavigateToKeys()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("menu_import_client_key_button")
                        ) {
                            Text("Import", fontSize = 12.sp)
                        }

                        IconButton(
                            onClick = onNavigateToKeys,
                            modifier = Modifier.testTag("menu_manage_keys_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Manage All Keys")
                        }
                    }
                }
            }

            Text(
                text = "Navigation & Observability Tools",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp)
            )

            // SFTP Files Card
            MenuActionCard(
                icon = Icons.Default.Folder,
                title = "Split-Pane SFTP Explorer",
                subtitle = "Split-pane file manager with drag & drop transfers between Android & remote server",
                badge = "Drag & Drop",
                badgeColor = MaterialTheme.colorScheme.primary,
                onClick = onNavigateToSftp
            )

            // Saved Sessions Card
            MenuActionCard(
                icon = Icons.Default.Lan,
                title = "Saved Sessions & Profiles",
                subtitle = "Room-backed connection profiles with hosts, ports, users, and associated private keys",
                badge = "Room DB",
                badgeColor = Color(0xFF3B82F6),
                onClick = onNavigateToSavedSessions
            )

            // SSH Servers & Fingerprints Card
            MenuActionCard(
                icon = Icons.Default.Security,
                title = "SSH Host Keys & Fingerprints",
                subtitle = "Manage trusted SSH host keys, SHA-256 fingerprints, and MITM verification",
                badge = "TOFU Security",
                badgeColor = Color(0xFFF59E0B),
                onClick = onNavigateToServers
            )

            // Encrypted Keys Card
            MenuActionCard(
                icon = Icons.Default.Key,
                title = "SSH Key Manager",
                subtitle = "Hardware-backed AES-256 encrypted RSA & ECDSA keypairs",
                badge = "Hardware TEE",
                badgeColor = Color(0xFF10B981),
                onClick = onNavigateToKeys
            )

            // Fed Remote Code Editor Card
            MenuActionCard(
                icon = Icons.Default.Code,
                title = "Fed Remote Code Editor",
                subtitle = "Directly open, edit, and save remote files on the server",
                badge = "In-App Editor",
                badgeColor = MaterialTheme.colorScheme.tertiary,
                onClick = onNavigateToEditor
            )

            // Macro Manager Card
            MenuActionCard(
                icon = Icons.Default.PlayArrow,
                title = "Terminal Macro Manager",
                subtitle = "Record & trigger sequence commands with 1 tap on the keybar",
                badge = "Keybar Macros",
                badgeColor = Color(0xFFF59E0B),
                onClick = onNavigateToMacros
            )

            // Settings & Themes Card
            MenuActionCard(
                icon = Icons.Default.Settings,
                title = "Settings & Rainglow Themes",
                subtitle = "Customize 14+ terminal palettes, font size, and cursor styles",
                badge = "Rainglow.io",
                badgeColor = Color(0xFFE95678),
                onClick = onNavigateToSettings
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Swipe hint
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Tip: You can hold the terminal screen and swipe left anytime to open this menu.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badge: String,
    badgeColor: Color,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = badgeColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = badgeColor.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = badge,
                            color = badgeColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

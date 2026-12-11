package com.example.ui.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.contracts.Outcome
import com.example.core.contracts.SecretVault
import com.example.core.contracts.getOrElse
import com.example.data.model.SavedSessionEntity
import com.example.data.model.SshAuthType
import com.example.data.model.SshKeyEntity
import com.example.theme.RainglowThemes

private val AVAILABLE_ACCENT_COLORS = listOf(
    "#3B82F6", // Blue
    "#10B981", // Emerald
    "#8B5CF6", // Purple
    "#F59E0B", // Amber
    "#EF4444", // Crimson
    "#06B6D4", // Cyan
    "#EC4899" // Pink
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditSessionDialog(
    initialSession: SavedSessionEntity? = null,
    vault: SecretVault,
    availableKeys: List<SshKeyEntity>,
    isTestingConnection: Boolean = false,
    testMessage: String? = null,
    onTestConnection: (host: String, port: Int) -> Unit,
    onSave: (SavedSessionEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialSession?.name ?: "") }
    var host by remember { mutableStateOf(initialSession?.host ?: "") }
    var port by remember { mutableIntStateOf(initialSession?.port ?: 22) }
    var username by remember { mutableStateOf(initialSession?.username ?: "root") }
    var groupTag by remember { mutableStateOf(initialSession?.groupTag ?: "Default") }
    var selectedColor by remember { mutableStateOf(initialSession?.colorHex ?: "#3B82F6") }
    var authType by remember { mutableStateOf(initialSession?.authType ?: SshAuthType.PASSWORD) }

    val initialSecret = remember(initialSession) {
        vault.decrypt(initialSession?.encryptedPassword.orEmpty())
    }
    var passwordOrPassphrase by remember(initialSecret) {
        mutableStateOf(when (initialSecret) {
            is Outcome.Ok -> initialSecret.value
            is Outcome.Err -> ""
        })
    }
    var saveError by remember(initialSecret) { mutableStateOf<String?>(null) }
    val initialSecretError = (initialSecret as? Outcome.Err)?.error
    val needsReplacement = initialSecretError != null && passwordOrPassphrase.isEmpty()

    var selectedKeyId by remember {
        mutableStateOf(initialSession?.privateKeyId ?: availableKeys.firstOrNull()?.id)
    }
    var selectedThemeId by remember { mutableStateOf(initialSession?.defaultThemeId ?: "aztec") }
    var startupCommand by remember { mutableStateOf(initialSession?.startupCommand ?: "") }
    var isFavorite by remember { mutableStateOf(initialSession?.isFavorite ?: false) }

    var keyDropdownExpanded by remember { mutableStateOf(false) }
    var themeDropdownExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color(android.graphics.Color.parseColor(selectedColor)))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (initialSession == null) "New Saved Session" else "Edit Saved Session",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Session Profile Name
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Session Name / Label") },
                    placeholder = { Text("e.g. Production API Node") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("session_name_input")
                )

                // Host and Port
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("Hostname / IP") },
                        placeholder = { Text("10.0.0.1 or domain") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(2.4f)
                            .testTag("session_host_input")
                    )
                    OutlinedTextField(
                        value = port.toString(),
                        onValueChange = { port = it.toIntOrNull() ?: 22 },
                        label = { Text("Port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("session_port_input")
                    )
                }

                // Port Quick Selection Chips
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Common Ports:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf(22, 2222, 8022).forEach { p ->
                        Surface(
                            color = if (port == p) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.clickable { port = p }
                        ) {
                            Text(
                                text = p.toString(),
                                fontSize = 11.sp,
                                fontWeight = if (port == p) FontWeight.Bold else FontWeight.Normal,
                                color = if (port == p) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Username with Quick Suggestions
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("session_username_input")
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Presets:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf("root", "ubuntu", "ec2-user", "admin", "debian").forEach { u ->
                        Surface(
                            color = if (username == u) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.clickable { username = u }
                        ) {
                            Text(
                                text = u,
                                fontSize = 11.sp,
                                fontWeight = if (username == u) FontWeight.Bold else FontWeight.Normal,
                                color = if (username == u) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Group / Category Tag
                OutlinedTextField(
                    value = groupTag,
                    onValueChange = { groupTag = it },
                    label = { Text("Group / Category Tag") },
                    placeholder = { Text("e.g. Production, Staging, Telemetry") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // Color Selection
                Text("Profile Accent Color", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AVAILABLE_ACCENT_COLORS.forEach { hex ->
                        val color = Color(android.graphics.Color.parseColor(hex))
                        val isSelected = selectedColor.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (isSelected) 2.5.dp else 0.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                // Authentication Method
                Text("Authentication Method", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(
                        selected = authType == SshAuthType.PRIVATE_KEY,
                        onClick = { authType = SshAuthType.PRIVATE_KEY },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Private Key")
                            }
                        },
                        modifier = Modifier.testTag("auth_private_key_chip")
                    )
                    FilterChip(
                        selected = authType == SshAuthType.PASSWORD,
                        onClick = { authType = SshAuthType.PASSWORD },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Password")
                            }
                        },
                        modifier = Modifier.testTag("auth_password_chip")
                    )
                }

                if (authType == SshAuthType.PRIVATE_KEY) {
                    var showKeystoreSelector by remember { mutableStateOf(false) }

                    // Private Key Selector Dropdown
                    if (availableKeys.isEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "No SSH keys stored in Android Keystore yet.",
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = "Generate, import, or save a key in SSH Keys & Verification, or switch to Password authentication.",
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    } else {
                        ExposedDropdownMenuBox(
                            expanded = keyDropdownExpanded,
                            onExpandedChange = { keyDropdownExpanded = it }
                        ) {
                            val activeKey = availableKeys.find { it.id == selectedKeyId }
                            val displayText = if (activeKey != null) {
                                "${activeKey.name} (${activeKey.keyType})"
                            } else {
                                "Select Private Key"
                            }

                            OutlinedTextField(
                                value = displayText,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Android Keystore Private Key") },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(
                                        expanded = keyDropdownExpanded
                                    )
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                                    .testTag("session_private_key_dropdown")
                            )

                            ExposedDropdownMenu(
                                expanded = keyDropdownExpanded,
                                onDismissRequest = { keyDropdownExpanded = false }
                            ) {
                                availableKeys.forEach { key ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    "${key.name} • ${key.keyType} (Keystore AES-256)",
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    text = key.fingerprint.take(28) + "...",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 10.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            selectedKeyId = key.id
                                            keyDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { showKeystoreSelector = true },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("open_keystore_key_selector_button")
                        ) {
                            Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Choose from Android Keystore Vault (${availableKeys.size})", fontSize = 12.sp)
                        }

                        if (showKeystoreSelector) {
                            com.example.ui.keys.KeystoreKeySelectorDialog(
                                availableKeys = availableKeys,
                                selectedKeyId = selectedKeyId,
                                vaultStatus = remember(vault) { vault.status() },
                                isEncryptedEnvelope = vault::isEncryptedEnvelope,
                                onSelectKey = { chosen ->
                                    selectedKeyId = chosen.id
                                },
                                onDismiss = { showKeystoreSelector = false }
                            )
                        }

                        OutlinedTextField(
                            value = passwordOrPassphrase,
                            onValueChange = { passwordOrPassphrase = it },
                            label = { Text("Key Passphrase (optional)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = passwordOrPassphrase,
                        onValueChange = { passwordOrPassphrase = it },
                        label = { Text("Password (AES-256 encrypted)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("session_password_input")
                    )
                }

                // Startup Command
                OutlinedTextField(
                    value = startupCommand,
                    onValueChange = { startupCommand = it },
                    label = { Text("Startup Command (optional)") },
                    placeholder = { Text("e.g. tmux attach || tmux, or htop") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // Theme selection
                ExposedDropdownMenuBox(
                    expanded = themeDropdownExpanded,
                    onExpandedChange = { themeDropdownExpanded = it }
                ) {
                    val activeTheme = RainglowThemes.getThemeById(selectedThemeId)
                    OutlinedTextField(
                        value = activeTheme.name,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Terminal Theme") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = themeDropdownExpanded) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = themeDropdownExpanded,
                        onDismissRequest = { themeDropdownExpanded = false }
                    ) {
                        RainglowThemes.allThemes.forEach { theme ->
                            DropdownMenuItem(
                                text = { Text(theme.name) },
                                onClick = {
                                    selectedThemeId = theme.id
                                    themeDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                // Test Connection Handshake Action
                OutlinedButton(
                    onClick = {
                        onTestConnection(host.trim(), port)
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("test_session_connection_button")
                ) {
                    if (isTestingConnection) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Testing TCP & SSH Handshake...", fontSize = 12.sp)
                    } else {
                        Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Test Connection Reachability", fontSize = 12.sp)
                    }
                }

                testMessage?.let { msg ->
                    val isOk = msg.startsWith("✓")
                    val isPending = msg.startsWith("⏳")
                    val bgColor = when {
                        isOk -> Color(0xFF10B981).copy(alpha = 0.15f)
                        isPending -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.errorContainer
                    }
                    val fgColor = when {
                        isOk -> Color(0xFF10B981)
                        isPending -> MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.onErrorContainer
                    }
                    Surface(
                        color = bgColor,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_session_connection_result")
                    ) {
                        Text(
                            text = msg,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = fgColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
                if (initialSecretError != null && passwordOrPassphrase.isEmpty()) {
                    Text(
                        "${initialSecretError.description} Enter a replacement to save.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
                saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                enabled = !needsReplacement,
                onClick = {
                    if (host.isNotBlank()) {
                        val encryptedSecret = vault.encrypt(passwordOrPassphrase).getOrElse {
                            saveError = it.description
                            return@Button
                        }

                        val associatedKeyAlias = availableKeys.find { it.id == selectedKeyId }?.name

                        val finalSession = (
                            initialSession ?: SavedSessionEntity(
                                name = name.ifEmpty { host.trim() },
                                host = host.trim()
                            )
                            ).copy(
                            name = name.ifEmpty { host.trim() },
                            host = host.trim(),
                            port = port,
                            username = username.trim().ifEmpty { "root" },
                            authType = authType,
                            encryptedPassword = encryptedSecret,
                            privateKeyId = if (authType == SshAuthType.PRIVATE_KEY) selectedKeyId else null,
                            privateKeyAlias = if (authType == SshAuthType.PRIVATE_KEY) associatedKeyAlias else null,
                            groupTag = groupTag.trim().ifEmpty { "Default" },
                            colorHex = selectedColor,
                            defaultThemeId = selectedThemeId,
                            startupCommand = startupCommand.trim(),
                            isFavorite = isFavorite
                        )
                        onSave(finalSession)
                    }
                },
                modifier = Modifier.testTag("save_session_confirm_button")
            ) {
                Text("Save Profile")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

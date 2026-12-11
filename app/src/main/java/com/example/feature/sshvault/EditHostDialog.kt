package com.example.feature.sshvault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.contracts.Outcome
import com.example.core.contracts.getOrElse
import com.example.data.model.SshAuthType
import com.example.data.model.SshHost
import com.example.data.model.SshKeyEntity
import com.example.theme.RainglowThemes
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditHostDialog(
    vault: SshVaultShell,
    initialHost: SshHost? = null,
    availableKeys: List<SshKeyEntity>,
    onSave: (SshHost) -> Unit,
    onDismiss: () -> Unit
) {
    var label by remember { mutableStateOf(initialHost?.label ?: "") }
    var host by remember { mutableStateOf(initialHost?.host ?: "") }
    var port by remember { mutableIntStateOf(initialHost?.port ?: 22) }
    var username by remember { mutableStateOf(initialHost?.username ?: "root") }
    var authType by remember { mutableStateOf(initialHost?.authType ?: SshAuthType.PASSWORD) }
    val initialSecret = remember(initialHost, vault) { vault.decrypt(initialHost?.encryptedSecret.orEmpty()) }
    var passwordOrPassphrase by remember(initialSecret) {
        mutableStateOf(when (initialSecret) {
            is Outcome.Ok -> initialSecret.value
            is Outcome.Err -> ""
        })
    }
    var saveError by remember(initialSecret) { mutableStateOf<String?>(null) }
    val initialSecretError = (initialSecret as? Outcome.Err)?.error
    val vaultState = SshVaultReducer.reduce(
        SshVaultState(requiresReplacement = initialSecretError != null),
        SshVaultEvent.SecretEdited(hasValue = passwordOrPassphrase.isNotBlank()),
    )
    var selectedKeyId by remember { mutableStateOf(initialHost?.keyId ?: availableKeys.firstOrNull()?.id) }
    var selectedThemeId by remember { mutableStateOf(initialHost?.defaultThemeId ?: "aztec") }
    var startupCommand by remember { mutableStateOf(initialHost?.startupCommand ?: "") }
    var terminalType by remember {
        mutableStateOf(
            initialHost?.terminalType?.ifEmpty { com.example.data.model.DEFAULT_TERMINAL_TYPE }
                ?: com.example.data.model.DEFAULT_TERMINAL_TYPE
        )
    }

    var themeDropdownExpanded by remember { mutableStateOf(false) }
    var keyDropdownExpanded by remember { mutableStateOf(false) }
    var showKeystoreSelector by remember { mutableStateOf(false) }

    if (showKeystoreSelector) {
        com.example.ui.keys.KeystoreKeySelectorDialog(
            availableKeys = availableKeys,
            selectedKeyId = selectedKeyId,
            vaultStatus = vault.vaultStatus,
            isEncryptedEnvelope = vault.isEncryptedEnvelope,
            onSelectKey = { chosenKey ->
                selectedKeyId = chosenKey.id
                authType = SshAuthType.PRIVATE_KEY
                showKeystoreSelector = false
            },
            onDismiss = { showKeystoreSelector = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialHost == null) "New SSH Host" else "Edit SSH Host") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Profile Label (e.g. Production Web)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("Hostname / IP") },
                        singleLine = true,
                        modifier = Modifier.weight(2.5f)
                    )
                    OutlinedTextField(
                        value = port.toString(),
                        onValueChange = { port = it.toIntOrNull() ?: 22 },
                        label = { Text("Port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Auth Type selector
                Text("Authentication Method")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = authType == SshAuthType.PASSWORD,
                        onClick = { authType = SshAuthType.PASSWORD },
                        label = { Text("Password") }
                    )
                    FilterChip(
                        selected = authType == SshAuthType.PRIVATE_KEY,
                        onClick = { authType = SshAuthType.PRIVATE_KEY },
                        label = { Text("Keypair") }
                    )
                }

                if (authType == SshAuthType.PASSWORD) {
                    OutlinedTextField(
                        value = passwordOrPassphrase,
                        onValueChange = { passwordOrPassphrase = it },
                        label = { Text("Password (encrypted securely)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    // Key selection dropdown + Android Keystore Vault Selector
                    if (availableKeys.isEmpty()) {
                        Text(
                            text = "No SSH keys saved in Android Keystore yet. Save or generate one in Key Manager.",
                            color = androidx.compose.ui.graphics.Color(0xFFE57373)
                        )
                    } else {
                        ExposedDropdownMenuBox(
                            expanded = keyDropdownExpanded,
                            onExpandedChange = { keyDropdownExpanded = it }
                        ) {
                            val activeKey = availableKeys.find { it.id == selectedKeyId }
                            val activeKeyName = activeKey?.let {
                                val ksTag = if (vault.isEncryptedEnvelope(it.encryptedPrivateKey)) " [Keystore AES-256]" else ""
                                "${it.name}$ksTag"
                            } ?: "Select Key"
                            OutlinedTextField(
                                value = activeKeyName,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Private Key (Android Keystore)") },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(
                                        expanded = keyDropdownExpanded
                                    )
                                },
                                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = keyDropdownExpanded,
                                onDismissRequest = { keyDropdownExpanded = false }
                            ) {
                                for (key in availableKeys) {
                                    DropdownMenuItem(
                                        text = { Text("${key.name} (${key.keyType} • Keystore AES-256)") },
                                        onClick = {
                                            selectedKeyId = key.id
                                            keyDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        androidx.compose.material3.OutlinedButton(
                            onClick = { showKeystoreSelector = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("open_host_keystore_key_selector_button")
                        ) {
                            Text("Choose from Android Keystore Vault (${availableKeys.size} keys)")
                        }

                        OutlinedTextField(
                            value = passwordOrPassphrase,
                            onValueChange = { passwordOrPassphrase = it },
                            label = { Text("Passphrase (optional)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Default Theme selection
                ExposedDropdownMenuBox(
                    expanded = themeDropdownExpanded,
                    onExpandedChange = { themeDropdownExpanded = it }
                ) {
                    val activeThemeName = RainglowThemes.getThemeById(selectedThemeId).name
                    OutlinedTextField(
                        value = activeThemeName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Default Rainglow Theme") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = themeDropdownExpanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = themeDropdownExpanded,
                        onDismissRequest = { themeDropdownExpanded = false }
                    ) {
                        for (th in RainglowThemes.allThemes) {
                            DropdownMenuItem(
                                text = { Text(th.name) },
                                onClick = {
                                    selectedThemeId = th.id
                                    themeDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = startupCommand,
                    onValueChange = { startupCommand = it },
                    label = { Text("Startup Command (optional, e.g. tmux)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Terminal Type (TERM)")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = terminalType == com.example.data.model.DEFAULT_TERMINAL_TYPE,
                        onClick = { terminalType = com.example.data.model.DEFAULT_TERMINAL_TYPE },
                        label = { Text("xterm-256color (Default)") },
                        modifier = Modifier.testTag("term_type_xterm256_chip")
                    )
                    FilterChip(
                        selected = terminalType == com.example.data.model.KITTY_TERMINAL_TYPE,
                        onClick = { terminalType = com.example.data.model.KITTY_TERMINAL_TYPE },
                        label = { Text("xterm-kitty (Opt-in)") },
                        modifier = Modifier.testTag("term_type_kitty_chip")
                    )
                }

                var isTestingHost by remember { mutableStateOf(false) }
                var testHostMessage by remember { mutableStateOf<String?>(null) }
                val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()

                androidx.compose.material3.OutlinedButton(
                    onClick = {
                        val cleanHost = host.trim()
                        if (cleanHost.isEmpty()) {
                            testHostMessage = "✗ Please enter a valid hostname or IP address first."
                        } else {
                            isTestingHost = true
                            testHostMessage = "⏳ Testing TCP & SSH handshake to $cleanHost:$port..."
                            coroutineScope.launch {
                                val res = vault.probe(cleanHost, port)
                                testHostMessage = res.getOrElse { err ->
                                    err.message ?: "✗ Could not reach $cleanHost:$port"
                                }
                                isTestingHost = false
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("test_host_connection_button")
                ) {
                    if (isTestingHost) {
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.height(16.dp).width(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Testing TCP & SSH Handshake...")
                    } else {
                        Text("Test Connection Reachability")
                    }
                }

                testHostMessage?.let { msg ->
                    val isOk = msg.startsWith("✓")
                    androidx.compose.material3.Surface(
                        color = if (isOk) {
                            androidx.compose.ui.graphics.Color(0xFF10B981).copy(alpha = 0.15f)
                        } else {
                            androidx.compose.material3.MaterialTheme.colorScheme.errorContainer
                        },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            color = if (isOk) {
                                androidx.compose.ui.graphics.Color(0xFF10B981)
                            } else {
                                androidx.compose.material3.MaterialTheme.colorScheme.onErrorContainer
                            },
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
                enabled = vaultState.canSave,
                onClick = {
                    if (host.isNotBlank()) {
                        val encryptedSecret = vault.encrypt(passwordOrPassphrase).getOrElse {
                            saveError = it.description
                            return@Button
                        }

                        val newHost = (initialHost ?: SshHost(label = label.ifEmpty { host }, host = host)).copy(
                            label = label.ifEmpty { host },
                            host = host.trim(),
                            port = port,
                            username = username.trim(),
                            authType = authType,
                            encryptedSecret = encryptedSecret,
                            keyId = selectedKeyId,
                            defaultThemeId = selectedThemeId,
                            startupCommand = startupCommand.trim(),
                            terminalType = terminalType
                        )
                        onSave(newHost)
                    }
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

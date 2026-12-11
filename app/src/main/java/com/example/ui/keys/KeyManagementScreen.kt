package com.example.ui.keys

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.contracts.Outcome
import com.example.core.contracts.getOrElse
import com.example.data.db.AppDatabase
import com.example.data.model.SshAuthType
import com.example.data.model.SshHost
import com.example.data.model.SshKeyEntity
import com.example.data.security.KeystoreManager
import com.example.data.security.SshKeyGenerator
import com.example.data.security.VaultOperationException
import com.example.data.ssh.KeyDeploymentResult
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SshCommandResult
import com.example.data.ssh.SshService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun KeyManagementScreen(
    database: AppDatabase,
    sessionManager: SessionManager? = null,
    onHostConnected: (() -> Unit)? = null,
    onOpenSftpForHost: (() -> Unit)? = null,
    onNavigateBack: (() -> Unit)? = null,
    startWithGenerate: Boolean = false,
    startWithImport: Boolean = false,
    initialTab: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keys by database.sshKeyDao().getAllKeys().collectAsState(initial = emptyList())
    val hosts by database.sshHostDao().getAllHosts().collectAsState(initial = emptyList())
    val savedSessions by database.savedSessionDao().getAllSessions().collectAsState(initial = emptyList())
    val knownHosts by database.knownHostDao().getAllKnownHosts().collectAsState(initial = emptyList())

    var selectedSectionTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var showGenerateDialog by remember { mutableStateOf(startWithGenerate) }
    var showImportDialog by remember { mutableStateOf(startWithImport) }
    var showKeystoreVaultDialog by remember { mutableStateOf(false) }
    var keyToAssignServers by remember { mutableStateOf<SshKeyEntity?>(null) }
    var keyToExport by remember { mutableStateOf<SshKeyEntity?>(null) }
    var showExportAllDialog by remember { mutableStateOf(false) }
    var keyToDelete by remember { mutableStateOf<SshKeyEntity?>(null) }
    var keyToDeployToVps by remember { mutableStateOf<SshKeyEntity?>(null) }
    var keyForRemoteExec by remember { mutableStateOf<SshKeyEntity?>(null) }
    var isGenerating by remember { mutableStateOf(false) }

    fun copyToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, "Copied $label to clipboard", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        floatingActionButton = {
            if (selectedSectionTab == 0) {
                FloatingActionButton(
                    onClick = { showGenerateDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("generate_ssh_key_fab")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Generate SSH Key")
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            // Unified Screen Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onNavigateBack != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(40.dp)
                        ) {
                            IconButton(
                                onClick = onNavigateBack,
                                modifier = Modifier.testTag("key_manager_back_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SSH Keys & Verification",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Client Keystore (AES-256) • Host Fingerprints & TOFU",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Unified Segmented Tab Bar: Client Keys vs Host Keys & Verification
            androidx.compose.material3.TabRow(
                selectedTabIndex = selectedSectionTab,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                androidx.compose.material3.Tab(
                    selected = selectedSectionTab == 0,
                    onClick = { selectedSectionTab = 0 },
                    text = {
                        Text(
                            text = "Client Keys (${keys.size})",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    modifier = Modifier.testTag("key_manager_tab_client_keys")
                )
                androidx.compose.material3.Tab(
                    selected = selectedSectionTab == 1,
                    onClick = { selectedSectionTab = 1 },
                    text = {
                        Text(
                            text = "Host Verification (${knownHosts.size})",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    modifier = Modifier.testTag("key_manager_tab_host_verification")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (selectedSectionTab == 1) {
                val application = context.applicationContext as com.example.PkTermApplication
                com.example.ui.connections.HostListScreen(
                    store = remember(database) { com.example.data.repository.SshInventoryStore(database) },
                    sessionManager = sessionManager ?: application.sessionManager,
                    onHostConnected = { onHostConnected?.invoke() },
                    onOpenSftpForHost = { onOpenSftpForHost?.invoke() },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            } else {
                // Equal-width Portrait Quick Action Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { showImportDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("import_ssh_key_button")
                    ) {
                        Text("Import", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    if (keys.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showExportAllDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .testTag("export_all_ssh_keys_button")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Export Key", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = { showKeystoreVaultDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("keystore_vault_save_button")
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Keystore", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    Button(
                        onClick = { showGenerateDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("generate_ssh_key_button")
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("New Key", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Security & Android Keystore Encrypted Storage Banner
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showKeystoreVaultDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Android Keystore Encrypted Storage (AES-256-GCM)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Save SSH private keys locally in Android Keystore, select keys for server connections, or import/export keys.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (keys.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 28.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    modifier = Modifier.size(60.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Key,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = "No SSH keys generated yet",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Generate an SSH key pair or save a private key into Android Keystore to connect",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(18.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { showImportDialog = true },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .testTag("empty_state_import_key_button")
                                    ) {
                                        Text(
                                            "Import Existing Key",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Button(
                                        onClick = { showGenerateDialog = true },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .testTag("empty_state_generate_key_button")
                                    ) {
                                        Icon(
                                            Icons.Default.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            "Generate SSH Key",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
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
                        items(keys, key = { it.id }) { key ->
                            val linkedHostLabels = (
                                hosts.filter { it.keyId == key.id }.map { it.label.ifEmpty { it.host } } +
                                    savedSessions.filter { it.privateKeyId == key.id }.map { it.name.ifEmpty { it.host } }
                                ).distinct()
                            KeyCard(
                                key = key,
                                linkedHostNames = linkedHostLabels,
                                onCopyPublic = { copyToClipboard("Public Key", key.publicKey) },
                                onCopyAuthorizedHostsCmd = {
                                    val cmd = SshKeyGenerator.buildAuthorizedKeysInstallCommand(
                                        publicKeyOpenSsh = key.publicKey,
                                        targetMode = SshKeyGenerator.AuthorizedFileTarget.BOTH
                                    )
                                    copyToClipboard("VPS .ssh/authorized_hosts install command", cmd)
                                },
                                onAssignToServers = { keyToAssignServers = key },
                                onExportKey = { keyToExport = key },
                                onDeployToVps = { keyToDeployToVps = key },
                                onRunRemoteExec = { keyForRemoteExec = key },
                                onDelete = { keyToDelete = key }
                            )
                        }
                    }
                }
            }
        }
    }

    // Generate Key Dialog
    if (showGenerateDialog) {
        var selectedType by remember { mutableStateOf(SshKeyGenerator.KeyType.ED25519) }
        var keyName by remember { mutableStateOf("id_ed25519_vps") }
        var comment by remember { mutableStateOf("vtneo@android") }
        var passphrase by remember { mutableStateOf("") }
        var openVpsDeployAfterCreate by remember { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { if (!isGenerating) showGenerateDialog = false },
            title = { Text("Generate SSH Keypair", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = keyName,
                        onValueChange = { keyName = it },
                        label = { Text("Key Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("key_name_input")
                    )

                    Text(
                        text = "Algorithm & Bit Strength",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SshKeyGenerator.KeyType.entries.forEach { type ->
                            FilterChip(
                                selected = selectedType == type,
                                onClick = {
                                    val prevDefault = "id_${selectedType.shortName.lowercase().replace("-", "_")}_vps"
                                    selectedType = type
                                    if (keyName == prevDefault || keyName == "id_rsa_kitty") {
                                        keyName = "id_${type.shortName.lowercase().replace("-", "_")}_vps"
                                    }
                                },
                                label = { Text(type.shortName, fontSize = 11.sp) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = comment,
                        onValueChange = { comment = it },
                        label = { Text("Comment (e.g. user@vps)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("key_comment_input")
                    )

                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("Passphrase (optional)") },
                        placeholder = { Text("Leave blank for passwordless key login") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("key_passphrase_input")
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openVpsDeployAfterCreate = !openVpsDeployAfterCreate }
                    ) {
                        Checkbox(
                            checked = openVpsDeployAfterCreate,
                            onCheckedChange = { openVpsDeployAfterCreate = it }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Add to VPS .ssh/authorized_hosts immediately after generating",
                            fontSize = 12.sp
                        )
                    }

                    if (isGenerating) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Generating ${selectedType.label} keypair via JSch...", fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isGenerating && keyName.isNotBlank(),
                    modifier = Modifier.testTag("confirm_generate_key_button"),
                    onClick = {
                        scope.launch {
                            isGenerating = true
                            try {
                                val generated = withContext(Dispatchers.Default) {
                                    SshKeyGenerator.generateKeyPair(
                                        type = selectedType,
                                        comment = comment,
                                        passphrase = passphrase
                                    )
                                }
                                val encryptedPriv = KeystoreManager.encrypt(generated.privateKeyPem).getOrElse {
                                    throw VaultOperationException(it)
                                }
                                val keyEntity = SshKeyEntity(
                                    name = keyName.trim(),
                                    keyType = selectedType.label,
                                    publicKey = generated.publicKeyOpenSsh,
                                    encryptedPrivateKey = encryptedPriv,
                                    fingerprint = generated.fingerprintSha256,
                                    hasPassphrase = passphrase.isNotEmpty()
                                )
                                database.sshKeyDao().insertKey(keyEntity)
                                Toast.makeText(
                                    context,
                                    "Generated ${keyEntity.name} (${selectedType.shortName})",
                                    Toast.LENGTH_SHORT
                                ).show()
                                showGenerateDialog = false
                                if (openVpsDeployAfterCreate) {
                                    keyToDeployToVps = keyEntity
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                            } finally {
                                isGenerating = false
                            }
                        }
                    }
                ) {
                    Text("Generate Keypair")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isGenerating,
                    onClick = { showGenerateDialog = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // Android Keystore Encrypted Vault Dialog
    if (showKeystoreVaultDialog) {
        SavePrivateKeyToKeystoreDialog(
            database = database,
            onDismiss = { showKeystoreVaultDialog = false }
        )
    }

    // Assign Key to Server Connections Dialog
    keyToAssignServers?.let { key ->
        AssignKeyToServersDialog(
            key = key,
            database = database,
            onDismiss = { keyToAssignServers = null }
        )
    }

    // Import Key or Bundle Dialog
    if (showImportDialog) {
        ImportSshKeyDialog(
            database = database,
            onDismiss = { showImportDialog = false }
        )
    }

    // Export Single Key or Full Key Bundle Dialog
    if (keyToExport != null || showExportAllDialog) {
        ExportSshKeyDialog(
            targetKey = keyToExport,
            allKeys = keys,
            allHosts = hosts,
            onCopyText = { label, text -> copyToClipboard(label, text) },
            onDismiss = {
                keyToExport = null
                showExportAllDialog = false
            }
        )
    }

    // Add Public Key to VPS (.ssh/authorized_hosts & .ssh/authorized_keys) Dialog
    keyToDeployToVps?.let { key ->
        DeployKeyToVpsDialog(
            key = key,
            savedHosts = hosts,
            database = database,
            sessionManager = sessionManager,
            onCopyText = { label, text -> copyToClipboard(label, text) },
            onConnectedToHost = {
                keyToDeployToVps = null
                onHostConnected?.invoke()
            },
            onDismiss = { keyToDeployToVps = null }
        )
    }

    // JSch ChannelExec Remote Command Runner Dialog
    keyForRemoteExec?.let { key ->
        RemoteExecRunnerDialog(
            key = key,
            savedHosts = hosts,
            database = database,
            sessionManager = sessionManager,
            onDismiss = { keyForRemoteExec = null }
        )
    }

    // Delete Confirmation Dialog
    keyToDelete?.let { key ->
        AlertDialog(
            onDismissRequest = { keyToDelete = null },
            title = { Text("Delete SSH Key") },
            text = {
                Text(
                    "Are you sure you want to delete '${key.name}'? VPS profiles configured with this private key will no longer authenticate."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            database.sshKeyDao().deleteKey(key)
                            keyToDelete = null
                        }
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { keyToDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun KeyCard(
    key: SshKeyEntity,
    linkedHostNames: List<String>,
    onCopyPublic: () -> Unit,
    onCopyAuthorizedHostsCmd: () -> Unit,
    onAssignToServers: () -> Unit = {},
    onExportKey: () -> Unit,
    onDeployToVps: () -> Unit,
    onRunRemoteExec: () -> Unit,
    onDelete: () -> Unit
) {
    var showPublicKeyPreview by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ssh_key_card_${key.name}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = key.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (key.hasPassphrase) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Passphrase Protected",
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = key.keyType,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        color = Color(0xFF10B981).copy(alpha = 0.14f),
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = "Keystore AES-256",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF10B981),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showPublicKeyPreview = !showPublicKeyPreview },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = if (showPublicKeyPreview) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Toggle Public Key Preview",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(onClick = onCopyPublic, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = "Copy Public Key",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = key.fingerprint,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (linkedHostNames.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Linked Servers: ${linkedHostNames.joinToString(", ")}",
                    fontSize = 11.sp,
                    color = Color(0xFF10B981),
                    fontWeight = FontWeight.Medium
                )
            }

            if (showPublicKeyPreview) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "OpenSSH Public Key (.ssh/authorized_hosts | authorized_keys)",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Tap to Copy",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clickable { onCopyPublic() }
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = key.publicKey,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clickable { onCopyPublic() }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onAssignToServers,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("assign_key_to_servers_${key.name}")
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Servers", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                OutlinedButton(
                    onClick = onExportKey,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("export_ssh_key_${key.name}")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Export", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                OutlinedButton(
                    onClick = onRunRemoteExec,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("test_exec_key_${key.name}")
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Exec", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                OutlinedButton(
                    onClick = onCopyAuthorizedHostsCmd,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(12.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Cmd", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                Spacer(modifier = Modifier.weight(1f))

                Button(
                    onClick = onDeployToVps,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("add_to_vps_authorized_hosts_${key.name}")
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add to VPS", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeployKeyToVpsDialog(
    key: SshKeyEntity,
    savedHosts: List<SshHost>,
    database: AppDatabase,
    sessionManager: SessionManager?,
    onCopyText: (String, String) -> Unit,
    onConnectedToHost: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember {
        mutableIntStateOf(
            0
        )
    } // 0 = Auto-Deploy via JSch, 1 = Manual authorized_hosts Snippet
    var selectedHostId by remember { mutableStateOf(savedHosts.firstOrNull()?.id ?: "__new__") }
    var hostDropdownExpanded by remember { mutableStateOf(false) }

    val initialHost = remember(selectedHostId, savedHosts) {
        savedHosts.find { it.id == selectedHostId }
    }

    var vpsLabel by remember(initialHost) { mutableStateOf(initialHost?.label ?: "My VPS") }
    var vpsHost by remember(initialHost) { mutableStateOf(initialHost?.host ?: "") }
    var vpsPort by remember(initialHost) { mutableIntStateOf(initialHost?.port ?: 22) }
    var vpsUsername by remember(initialHost) { mutableStateOf(initialHost?.username ?: "root") }
    val savedBootstrap = remember(initialHost) {
        if (initialHost?.authType == SshAuthType.PASSWORD) {
            KeystoreManager.decrypt(initialHost.encryptedSecret)
        } else {
            Outcome.Ok("")
        }
    }
    var bootstrapPassword by remember(savedBootstrap) { mutableStateOf(savedBootstrap.getOrElse { "" }) }
    val bootstrapError = savedBootstrap.errorOrNull()?.takeIf { bootstrapPassword.isEmpty() }

    var targetMode by remember { mutableStateOf(SshKeyGenerator.AuthorizedFileTarget.BOTH) }
    var bindKeyToHostProfile by remember { mutableStateOf(true) }
    var isDeploying by remember { mutableStateOf(false) }
    var deployResult by remember { mutableStateOf<KeyDeploymentResult?>(null) }

    val installOneLiner = remember(key.publicKey, targetMode) {
        SshKeyGenerator.buildAuthorizedKeysInstallCommand(key.publicKey, targetMode)
    }

    suspend fun saveOrUpdateVpsHostWithKey(): SshHost {
        val existing = savedHosts.find { it.id == selectedHostId }
            ?: savedHosts.find { it.host.equals(vpsHost.trim(), ignoreCase = true) && it.port == vpsPort }

        val updatedHost = (
            existing ?: SshHost(
                label = vpsLabel.ifBlank { vpsHost.trim() },
                host = vpsHost.trim()
            )
            ).copy(
            label = vpsLabel.ifBlank { vpsHost.trim() },
            host = vpsHost.trim(),
            port = vpsPort,
            username = vpsUsername.trim().ifEmpty { "root" },
            authType = SshAuthType.PRIVATE_KEY,
            keyId = key.id
        )
        database.sshHostDao().insertHost(updatedHost)
        return updatedHost
    }

    AlertDialog(
        onDismissRequest = { if (!isDeploying) onDismiss() },
        title = {
            Column {
                Text(
                    text = "Add Key to VPS .ssh/authorized_hosts",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
                Text(
                    text = "Key: ${key.name} (${key.keyType})",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Mode Selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        label = { Text("Push via SSH (JSch)", fontSize = 11.sp) },
                        leadingIcon = {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        label = { Text("Shell Snippet / Copy", fontSize = 11.sp) },
                        leadingIcon = {
                            Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                    )
                }

                // Target File Selector (.ssh/authorized_hosts & .ssh/authorized_keys)
                Text(
                    text = "Target File on Remote VPS",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SshKeyGenerator.AuthorizedFileTarget.entries.forEach { mode ->
                        FilterChip(
                            selected = targetMode == mode,
                            onClick = { targetMode = mode },
                            label = { Text(mode.pathDescription, fontSize = 10.sp) }
                        )
                    }
                }

                if (selectedTab == 0) {
                    // Saved Host Selector or New VPS
                    if (savedHosts.isNotEmpty()) {
                        ExposedDropdownMenuBox(
                            expanded = hostDropdownExpanded,
                            onExpandedChange = { hostDropdownExpanded = it }
                        ) {
                            val selectedLabel = savedHosts.find { it.id == selectedHostId }?.let {
                                "${it.label} (${it.username}@${it.host}:${it.port})"
                            } ?: "+ New VPS Server"

                            OutlinedTextField(
                                value = selectedLabel,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Target VPS Server") },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = hostDropdownExpanded)
                                },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = hostDropdownExpanded,
                                onDismissRequest = { hostDropdownExpanded = false }
                            ) {
                                savedHosts.forEach { hostItem ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "${hostItem.label} (${hostItem.username}@${hostItem.host}:${hostItem.port})"
                                            )
                                        },
                                        onClick = {
                                            selectedHostId = hostItem.id
                                            hostDropdownExpanded = false
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("+ Enter New VPS Address") },
                                    onClick = {
                                        selectedHostId = "__new__"
                                        vpsLabel = "My VPS"
                                        vpsHost = ""
                                        vpsPort = 22
                                        vpsUsername = "root"
                                        bootstrapPassword = ""
                                        hostDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = vpsLabel,
                        onValueChange = { vpsLabel = it },
                        label = { Text("VPS Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = vpsHost,
                            onValueChange = { vpsHost = it },
                            label = { Text("VPS IP / Hostname") },
                            placeholder = { Text("e.g. 203.0.113.10") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(2.4f)
                                .testTag("vps_host_input")
                        )
                        OutlinedTextField(
                            value = vpsPort.toString(),
                            onValueChange = { vpsPort = it.toIntOrNull() ?: 22 },
                            label = { Text("Port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = vpsUsername,
                            onValueChange = { vpsUsername = it },
                            label = { Text("Username") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = bootstrapPassword,
                            onValueChange = { bootstrapPassword = it },
                            supportingText = {
                                bootstrapError?.let { Text("${it.description} Enter the password manually.") }
                            },
                            label = { Text("VPS Password") },
                            placeholder = { Text("For initial key push") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .weight(1.3f)
                                .testTag("vps_password_input")
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { bindKeyToHostProfile = !bindKeyToHostProfile }
                    ) {
                        Checkbox(
                            checked = bindKeyToHostProfile,
                            onCheckedChange = { bindKeyToHostProfile = it }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Configure this VPS host profile to authenticate with '${key.name}'",
                            fontSize = 12.sp
                        )
                    }

                    if (isDeploying) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Performing SSH handshake & installing key via JSch ChannelExec...",
                                fontSize = 12.sp
                            )
                        }
                    }

                    deployResult?.let { res ->
                        Surface(
                            color = if (res.success) {
                                Color(0xFF10B981).copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (res.success) Icons.Default.CheckCircle else Icons.Default.Shield,
                                        contentDescription = null,
                                        tint = if (res.success) Color(0xFF10B981) else MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (res.success) "Public Key Installed on VPS" else "SSH Push Notice",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = if (res.success) {
                                            Color(
                                                0xFF10B981
                                            )
                                        } else {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        }
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = res.message,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                res.handshakeInfo?.let { info ->
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Handshake: ${info.serverVersion} • ${info.hostKeyAlgorithm} • ${info.handshakeLatencyMs}ms",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Manual Snippet Tab for .ssh/authorized_hosts & .ssh/authorized_keys
                    Text(
                        text = "1. One-Liner Command for VPS Terminal / Web Console:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = installOneLiner,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    onCopyText("VPS authorized_hosts install command", installOneLiner)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy .ssh/authorized_hosts Install Command", fontSize = 12.sp)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "2. Raw Public Key Line (paste into ~/.ssh/authorized_hosts or ~/.ssh/authorized_keys):",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = key.publicKey,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    onCopyText("OpenSSH Public Key", key.publicKey)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy Raw Public Key", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selectedTab == 0) {
                    OutlinedButton(
                        enabled = !isDeploying && vpsHost.isNotBlank(),
                        onClick = {
                            scope.launch {
                                val privPem = KeystoreManager.decrypt(key.encryptedPrivateKey).getOrElse {
                                    Toast.makeText(context, it.description, Toast.LENGTH_LONG).show()
                                    return@launch
                                }
                                val updatedHost = saveOrUpdateVpsHostWithKey()
                                sessionManager?.connectToHost(
                                    host = updatedHost,
                                    privateKeyPem = privPem,
                                    publicKeyOpenSsh = key.publicKey
                                )
                                Toast.makeText(
                                    context,
                                    "Connecting to ${updatedHost.host} with key '${key.name}'...",
                                    Toast.LENGTH_SHORT
                                ).show()
                                onConnectedToHost()
                            }
                        }
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Bind & Connect", fontSize = 12.sp)
                    }

                    Button(
                        enabled = !isDeploying && vpsHost.isNotBlank() && bootstrapError == null,
                        modifier = Modifier.testTag("push_key_to_vps_button"),
                        onClick = {
                            scope.launch {
                                isDeploying = true
                                deployResult = null
                                try {
                                    val tempHost = SshHost(
                                        label = vpsLabel.ifBlank { vpsHost.trim() },
                                        host = vpsHost.trim(),
                                        port = vpsPort,
                                        username = vpsUsername.trim().ifEmpty { "root" },
                                        authType = if (bootstrapPassword.isNotEmpty()) SshAuthType.PASSWORD else SshAuthType.PRIVATE_KEY
                                    )
                                    val privPem = KeystoreManager.decrypt(key.encryptedPrivateKey).getOrElse {
                                        Toast.makeText(context, it.description, Toast.LENGTH_LONG).show()
                                        return@launch
                                    }
                                    val result = if (sessionManager != null) {
                                        sessionManager.deployPublicKeyToVps(
                                            host = tempHost,
                                            publicKeyOpenSsh = key.publicKey,
                                            privateKeyPemForVerification = privPem,
                                            bootstrapPassword = bootstrapPassword.takeIf { it.isNotEmpty() },
                                            targetMode = targetMode
                                        )
                                    } else {
                                        SshService.deployPublicKeyToVps(
                                            hostConfig = tempHost,
                                            publicKeyOpenSsh = key.publicKey,
                                            privateKeyPemForVerification = privPem,
                                            bootstrapPassword = bootstrapPassword.takeIf { it.isNotEmpty() },
                                            targetMode = targetMode,
                                            database = database
                                        )
                                    }
                                    deployResult = result
                                    if (bindKeyToHostProfile) {
                                        saveOrUpdateVpsHostWithKey()
                                    }
                                } finally {
                                    isDeploying = false
                                }
                            }
                        }
                    ) {
                        Text("Push Key via SSH", fontSize = 12.sp)
                    }
                } else {
                    Button(
                        onClick = {
                            onCopyText("VPS authorized_hosts install command", installOneLiner)
                        }
                    ) {
                        Text("Copy Install Cmd")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isDeploying,
                onClick = onDismiss
            ) {
                Text("Close")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RemoteExecRunnerDialog(
    key: SshKeyEntity,
    savedHosts: List<SshHost>,
    database: AppDatabase,
    sessionManager: SessionManager?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedHostId by remember { mutableStateOf(savedHosts.firstOrNull()?.id ?: "__custom__") }
    var hostDropdownExpanded by remember { mutableStateOf(false) }

    val initialHost = remember(selectedHostId, savedHosts) {
        savedHosts.find { it.id == selectedHostId }
    }

    var hostAddress by remember(initialHost) { mutableStateOf(initialHost?.host ?: "") }
    var port by remember(initialHost) { mutableIntStateOf(initialHost?.port ?: 22) }
    var username by remember(initialHost) { mutableStateOf(initialHost?.username ?: "root") }
    var commandInput by remember { mutableStateOf("whoami && uname -sr && ls -la ~/.ssh") }
    var isRunning by remember { mutableStateOf(false) }
    var execResult by remember { mutableStateOf<SshCommandResult?>(null) }

    val presetCommands = listOf(
        "whoami && uname -sr",
        "ls -la ~/.ssh",
        "cat ~/.ssh/authorized_hosts 2>/dev/null || cat ~/.ssh/authorized_keys",
        "uptime && free -m"
    )

    AlertDialog(
        onDismissRequest = { if (!isRunning) onDismiss() },
        title = {
            Column {
                Text("JSch ChannelExec Command Runner", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    text = "Authenticate with '${key.name}' & execute remote command",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (savedHosts.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = hostDropdownExpanded,
                        onExpandedChange = { hostDropdownExpanded = it }
                    ) {
                        val label = savedHosts.find { it.id == selectedHostId }?.let {
                            "${it.label} (${it.username}@${it.host}:${it.port})"
                        } ?: "Custom Host"

                        OutlinedTextField(
                            value = label,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Server") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = hostDropdownExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = hostDropdownExpanded,
                            onDismissRequest = { hostDropdownExpanded = false }
                        ) {
                            savedHosts.forEach { h ->
                                DropdownMenuItem(
                                    text = { Text("${h.label} (${h.username}@${h.host}:${h.port})") },
                                    onClick = {
                                        selectedHostId = h.id
                                        hostDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = hostAddress,
                        onValueChange = { hostAddress = it },
                        label = { Text("Host / IP") },
                        singleLine = true,
                        modifier = Modifier.weight(2f)
                    )
                    OutlinedTextField(
                        value = port.toString(),
                        onValueChange = { port = it.toIntOrNull() ?: 22 },
                        label = { Text("Port") },
                        singleLine = true,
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

                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    label = { Text("Remote Command (ChannelExec)") },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("channel_exec_command_input")
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    presetCommands.forEach { preset ->
                        FilterChip(
                            selected = commandInput == preset,
                            onClick = { commandInput = preset },
                            label = {
                                Text(
                                    text = preset.take(26) + if (preset.length > 26) "..." else "",
                                    fontSize = 10.sp
                                )
                            }
                        )
                    }
                }

                if (isRunning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Opening JSch ChannelExec & streaming output...", fontSize = 12.sp)
                    }
                }

                execResult?.let { result ->
                    HorizontalDivider()
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Exit Code: ${result.exitCode}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = if (result.isSuccess) Color(0xFF10B981) else MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = "${result.durationMs} ms",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            result.handshakeInfo?.let { info ->
                                Text(
                                    text = "${info.serverVersion} • ${info.hostKeyFingerprintSha256}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            if (result.stdout.isNotEmpty()) {
                                Text(
                                    text = result.stdout,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (result.stderr.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = result.stderr,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isRunning && hostAddress.isNotBlank() && commandInput.isNotBlank(),
                onClick = {
                    scope.launch {
                        isRunning = true
                        try {
                            val privPem = KeystoreManager.decrypt(key.encryptedPrivateKey).getOrElse {
                                Toast.makeText(context, it.description, Toast.LENGTH_LONG).show()
                                return@launch
                            }
                            val targetHost = (
                                initialHost ?: SshHost(
                                    label = hostAddress.trim(),
                                    host = hostAddress.trim()
                                )
                                ).copy(
                                host = hostAddress.trim(),
                                port = port,
                                username = username.trim().ifEmpty { "root" },
                                authType = SshAuthType.PRIVATE_KEY,
                                keyId = key.id
                            )
                            execResult = if (sessionManager != null) {
                                sessionManager.executeRemoteCommand(
                                    host = targetHost,
                                    command = commandInput,
                                    privateKeyPem = privPem,
                                    publicKeyOpenSsh = key.publicKey
                                )
                            } else {
                                SshService.executeRemoteCommand(
                                    hostConfig = targetHost,
                                    command = commandInput,
                                    privateKeyPem = privPem,
                                    publicKeyOpenSsh = key.publicKey,
                                    database = database
                                )
                            }
                        } finally {
                            isRunning = false
                        }
                    }
                }
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Run via ChannelExec")
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isRunning,
                onClick = onDismiss
            ) {
                Text("Close")
            }
        }
    )
}

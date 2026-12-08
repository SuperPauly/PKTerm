package com.example.ui.keys

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.contracts.VaultError
import com.example.core.contracts.getOrElse
import com.example.data.db.AppDatabase
import com.example.data.model.SshHost
import com.example.data.model.SshKeyEntity
import com.example.data.security.KeystoreManager
import com.example.data.security.SshKeyExportManager
import com.example.data.security.VaultOperationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dialog for viewing and exporting a single SSH key (PEM + Public Key) or a full JSON Key Backup Bundle (.kittykeys.json).
 * Supports:
 * - Direct decrypted PEM viewing & clipboard copy
 * - Optional passphrase encryption (PBKDF2-HMAC-SHA256 + AES-256-GCM)
 * - Saving to device storage via Android Storage Access Framework (SAF CreateDocument)
 * - Sharing via Android system Share Sheet
 */
@Composable
fun ExportSshKeyDialog(
    targetKey: SshKeyEntity?,
    allKeys: List<SshKeyEntity>,
    allHosts: List<SshHost> = emptyList(),
    onCopyText: (label: String, text: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 0 = Single Key PEM, 1 = Full JSON Key Bundle (.kittykeys.json)
    var exportMode by remember(targetKey) {
        mutableIntStateOf(if (targetKey != null) 0 else 1)
    }
    var exportAllInBundle by remember(targetKey) {
        mutableStateOf(targetKey == null)
    }
    var exportPassphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var revealPrivateKeyPem by remember { mutableStateOf(false) }
    var pendingSaveContent by remember { mutableStateOf("") }
    var isExporting by remember { mutableStateOf(false) }

    val decryptedPrivatePem = remember(targetKey) {
        if (targetKey != null) {
            try {
                SshKeyExportManager.decryptStoredPrivateKey(targetKey)
            } catch (e: Exception) {
                "Error decrypting key: ${e.message}"
            }
        } else {
            ""
        }
    }

    val bundleKeys = remember(targetKey, allKeys, exportAllInBundle) {
        if (exportAllInBundle || targetKey == null) allKeys else listOf(targetKey)
    }

    val saveDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri != null && pendingSaveContent.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(pendingSaveContent.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Saved exported key file to device", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    suspend fun buildCurrentExportPayload(): String = if (exportMode == 0 && targetKey != null) {
        SshKeyExportManager.exportSingleKeyPemAsync(
            keyEntity = targetKey,
            exportPassphrase = exportPassphrase.trim()
        )
    } else {
        SshKeyExportManager.exportKeyBundleJsonAsync(
            keys = bundleKeys,
            hosts = allHosts,
            exportPassphrase = exportPassphrase.trim()
        )
    }

    fun launchExportAction(onPayloadReady: (String) -> Unit) {
        if (isExporting) return
        scope.launch {
            isExporting = true
            try {
                val payload = buildCurrentExportPayload()
                onPayloadReady(payload)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                isExporting = false
            }
        }
    }

    fun suggestedFileName(): String {
        val cleanPassSuffix = if (exportPassphrase.isNotBlank()) "_encrypted" else ""
        return if (exportMode == 0 && targetKey != null) {
            val safeName = targetKey.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            "${safeName}$cleanPassSuffix.pem"
        } else if (!exportAllInBundle && targetKey != null) {
            val safeName = targetKey.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            "${safeName}$cleanPassSuffix.vtneokeys.json"
        } else {
            "vtneo_keys_backup$cleanPassSuffix.vtneokeys.json"
        }
    }

    fun shareExportPayload(payload: String, title: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, payload)
        }
        context.startActivity(Intent.createChooser(sendIntent, "Export SSH Key"))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (targetKey != null && exportMode == 0) {
                        "Export Key: ${targetKey.name}"
                    } else {
                        "Export SSH Key Backup"
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
                // Format selector chips
                Text(
                    text = "Export Format",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (targetKey != null) {
                        FilterChip(
                            selected = exportMode == 0,
                            onClick = { exportMode = 0 },
                            label = { Text("Single PEM Key", fontSize = 11.5.sp) },
                            modifier = Modifier.testTag("export_mode_single_pem_chip")
                        )
                    }
                    FilterChip(
                        selected = exportMode == 1,
                        onClick = { exportMode = 1 },
                        label = {
                            Text(
                                if (allKeys.size > 1) "JSON Bundle (${bundleKeys.size})" else "JSON Key Bundle",
                                fontSize = 11.5.sp
                            )
                        },
                        modifier = Modifier.testTag("export_mode_json_bundle_chip")
                    )
                }

                if (exportMode == 1 && targetKey != null && allKeys.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !exportAllInBundle,
                            onClick = { exportAllInBundle = false },
                            label = { Text("Only '${targetKey.name}'", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = exportAllInBundle,
                            onClick = { exportAllInBundle = true },
                            label = { Text("All ${allKeys.size} Stored Keys", fontSize = 11.sp) }
                        )
                    }
                }

                // Optional Passphrase Protection
                OutlinedTextField(
                    value = exportPassphrase,
                    onValueChange = { exportPassphrase = it },
                    label = { Text("Export Passphrase (Optional)") },
                    placeholder = { Text("Leave blank for direct unencrypted PEM/JSON") },
                    singleLine = true,
                    visualTransformation = if (showPassphrase) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showPassphrase = !showPassphrase }) {
                            Icon(
                                imageVector = if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle Passphrase Visibility"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_key_passphrase_input")
                )

                if (exportPassphrase.isNotBlank()) {
                    Surface(
                        color = Color(0xFF10B981).copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Encrypted with AES-256-GCM (PBKDF2-SHA256) before saving or sharing.",
                                fontSize = 11.sp,
                                color = Color(0xFF10B981)
                            )
                        }
                    }
                }

                // Single Key Preview (Public + Private PEM)
                if (targetKey != null && exportMode == 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "OpenSSH Public Key",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Copy Public",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clickable { onCopyText("Public Key", targetKey.publicKey) }
                                        .testTag("export_copy_public_key_button")
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = targetKey.publicKey,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Private Key (PEM)",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = if (revealPrivateKeyPem) "Hide PEM" else "Reveal PEM",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .clickable { revealPrivateKeyPem = !revealPrivateKeyPem }
                                            .testTag("export_toggle_private_pem_visibility")
                                    )
                                    Text(
                                        text = "Copy PEM",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clickable(enabled = !isExporting) {
                                                launchExportAction { payload ->
                                                    onCopyText("Private Key PEM", payload)
                                                }
                                            }
                                            .testTag("export_copy_private_pem_button")
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (revealPrivateKeyPem) {
                                    decryptedPrivatePem
                                } else {
                                    "-----BEGIN PRIVATE KEY-----\n••••••••••••••••••••••••••••••••••••••••••••\n-----END PRIVATE KEY----- (Tap 'Reveal PEM' to view)"
                                },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                maxLines = if (revealPrivateKeyPem) 10 else 3,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "JSON Key Backup Bundle (.vtneokeys.json)",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Includes ${bundleKeys.size} SSH keypair(s): ${bundleKeys.joinToString(
                                    ", "
                                ) { it.name }}. Ready to restore in 'Import Key' after updating or reinstalling.",
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                // Export Destination Buttons: Copy, Share Sheet, Save to Files
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = !isExporting,
                        onClick = {
                            launchExportAction { payload ->
                                val label = if (exportMode == 0) "Private Key PEM" else "SSH Key Bundle JSON"
                                onCopyText(label, payload)
                            }
                        },
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("export_key_copy_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Copy", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }

                    OutlinedButton(
                        enabled = !isExporting,
                        onClick = {
                            launchExportAction { payload ->
                                shareExportPayload(payload, suggestedFileName())
                            }
                        },
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("export_key_share_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Share", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        enabled = !isExporting,
                        onClick = {
                            launchExportAction { payload ->
                                pendingSaveContent = payload
                                saveDocumentLauncher.launch(suggestedFileName())
                            }
                        },
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("export_key_save_file_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Save File", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("export_key_done_button")
            ) {
                Text("Done")
            }
        }
    )
}

/**
 * Enhanced Import SSH Key Dialog supporting:
 * - Pasting a single Private Key PEM (unencrypted or passphrase-protected)
 * - Pasting or loading a `.vtneokeys.json` Multi-Key Backup Bundle
 * - Loading `.pem`, `.key`, or `.json` files directly from device storage via SAF OpenDocument
 */
@Composable
fun ImportSshKeyDialog(
    database: AppDatabase,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var importName by remember { mutableStateOf("imported_vps_key") }
    var keyPayloadInput by remember { mutableStateOf("") }
    var publicKeyInput by remember { mutableStateOf("") }
    var passphraseInput by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isImporting by remember { mutableStateOf(false) }

    val isBundleDetected = remember(keyPayloadInput) {
        SshKeyExportManager.isJsonKeyBundle(keyPayloadInput)
    }
    val isEncryptedPemDetected = remember(keyPayloadInput) {
        SshKeyExportManager.isEncryptedPemBlock(keyPayloadInput)
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    } ?: ""
                    withContext(Dispatchers.Main) {
                        if (text.isNotBlank()) {
                            keyPayloadInput = text.trim()
                            errorMessage = null
                            Toast.makeText(context, "Loaded key file", Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        errorMessage = "Could not read file: ${e.message}"
                    }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Import SSH Key or Backup Bundle", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Load from device files button
                OutlinedButton(
                    onClick = {
                        openDocumentLauncher.launch(arrayOf("*/*"))
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .testTag("import_key_file_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Load from File (.pem / .vtneokeys.json)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }

                if (isBundleDetected) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "VT-Neo Key Backup Bundle detected! All keys in the bundle will be restored with their original names and public keys.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = importName,
                        onValueChange = { importName = it },
                        label = { Text("Key Label") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("import_key_name_input")
                    )
                }

                OutlinedTextField(
                    value = keyPayloadInput,
                    onValueChange = {
                        keyPayloadInput = it
                        errorMessage = null
                    },
                    label = { Text("Private Key PEM or JSON Backup Bundle") },
                    placeholder = {
                        Text(
                            "-----BEGIN OPENSSH PRIVATE KEY----- or {\"format\":\"vtneo-key-bundle\"..."
                        )
                    },
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_key_pem_input")
                )

                if (!isBundleDetected) {
                    OutlinedTextField(
                        value = publicKeyInput,
                        onValueChange = { publicKeyInput = it },
                        label = { Text("Public Key (auto-derived if left blank)") },
                        placeholder = { Text("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("import_key_public_input")
                    )
                }

                OutlinedTextField(
                    value = passphraseInput,
                    onValueChange = {
                        passphraseInput = it
                        errorMessage = null
                    },
                    label = {
                        Text(
                            if (isBundleDetected || isEncryptedPemDetected) {
                                "Export / Bundle Passphrase (Required if encrypted)"
                            } else {
                                "Passphrase (if encrypted)"
                            }
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showPassphrase) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showPassphrase = !showPassphrase }) {
                            Icon(
                                imageVector = if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle Passphrase Visibility"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_key_passphrase_input")
                )

                errorMessage?.let { msg ->
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isImporting && keyPayloadInput.isNotBlank() && (isBundleDetected || importName.isNotBlank()),
                modifier = Modifier.testTag("confirm_import_key_button"),
                onClick = {
                    if (isImporting) return@Button
                    scope.launch {
                        isImporting = true
                        try {
                            val importedBundle = SshKeyExportManager.parseImportPayloadWithHostsAsync(
                                rawPayload = keyPayloadInput,
                                fallbackName = importName.trim(),
                                fallbackPublicKey = publicKeyInput.trim(),
                                passphrase = passphraseInput
                            )
                            val parsedKeys = importedBundle.keys
                            val sealedKeys = parsedKeys.map { item ->
                                val encryptedPriv = KeystoreManager.encrypt(item.privateKeyPem).getOrElse(::throwVaultError)
                                SshKeyEntity(
                                    id = item.id,
                                    name = item.name,
                                    keyType = item.keyType,
                                    publicKey = item.publicKey,
                                    encryptedPrivateKey = encryptedPriv,
                                    fingerprint = item.fingerprint,
                                    hasPassphrase = item.hasPassphrase
                                )
                            }
                            for (entity in sealedKeys) {
                                database.sshKeyDao().insertKey(entity)
                            }
                            for (host in importedBundle.hosts) {
                                database.sshHostDao().insertHost(host)
                            }
                            Toast.makeText(
                                context,
                                if (importedBundle.hosts.isNotEmpty()) {
                                    "Restored ${parsedKeys.size} SSH key(s) & ${importedBundle.hosts.size} server profile(s)"
                                } else if (parsedKeys.size == 1) {
                                    "Imported key '${parsedKeys.first().name}' securely"
                                } else {
                                    "Imported ${parsedKeys.size} SSH keys from bundle"
                                },
                                Toast.LENGTH_SHORT
                            ).show()
                            onDismiss()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            errorMessage = e.message ?: "Failed to import key"
                        } finally {
                            isImporting = false
                        }
                    }
                }
            ) {
                Text(if (isBundleDetected) "Restore Bundle" else "Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun throwVaultError(error: VaultError): Nothing =
    throw VaultOperationException(error)

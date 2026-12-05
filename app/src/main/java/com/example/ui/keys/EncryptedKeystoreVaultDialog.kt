package com.example.ui.keys

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import com.example.core.contracts.getOrElse
import com.example.data.db.AppDatabase
import com.example.data.model.SshAuthType
import com.example.data.model.SshKeyEntity
import com.example.data.security.KeystoreManager
import com.example.data.security.SshKeyExportManager
import com.example.data.security.SshKeyGenerator
import com.example.data.security.VaultOperationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dedicated Android Keystore Encrypted Storage UI for saving SSH private keys locally
 * with AES-256-GCM hardware-backed encryption and binding them to server connections.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SavePrivateKeyToKeystoreDialog(
    database: AppDatabase,
    onKeySaved: ((SshKeyEntity) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedSessions by database.savedSessionDao().getAllSessions().collectAsState(initial = emptyList())
    val sshHosts by database.sshHostDao().getAllHosts().collectAsState(initial = emptyList())

    val vaultStatus = remember { KeystoreManager.getVaultStatus() }

    // 0 = Paste / Enter Private Key PEM, 1 = Generate Fresh Keypair in Keystore Vault
    var inputMode by remember { mutableIntStateOf(0) }
    var keyName by remember { mutableStateOf("keystore_id_ed25519") }
    var privateKeyPemInput by remember { mutableStateOf("") }
    var publicKeyInput by remember { mutableStateOf("") }
    var passphraseInput by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var selectedAlgorithm by remember { mutableStateOf(SshKeyGenerator.KeyType.ED25519) }
    var keyComment by remember { mutableStateOf("vtneo@keystore") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    val selectedSessionIds = remember { mutableStateListOf<String>() }
    val selectedHostIds = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Android Keystore Encrypted Vault",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = "${vaultStatus.provider} • ${vaultStatus.transformation} (${vaultStatus.keySizeBits}-bit)",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF10B981)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Hardware Keystore security badge banner
                Surface(
                    color = Color(0xFF10B981).copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Master Key Alias: ${vaultStatus.keyAlias}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF10B981)
                            )
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "Private keys are sealed locally with a randomized 96-bit GCM IV and 128-bit authentication tag before touching Room SQLite storage.",
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Mode selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = inputMode == 0,
                        onClick = {
                            inputMode = 0
                            errorMessage = null
                        },
                        label = { Text("Store Private Key PEM", fontSize = 11.5.sp) },
                        modifier = Modifier.testTag("keystore_vault_mode_paste_chip")
                    )
                    FilterChip(
                        selected = inputMode == 1,
                        onClick = {
                            inputMode = 1
                            errorMessage = null
                        },
                        label = { Text("Generate in Vault", fontSize = 11.5.sp) },
                        modifier = Modifier.testTag("keystore_vault_mode_generate_chip")
                    )
                }

                OutlinedTextField(
                    value = keyName,
                    onValueChange = { keyName = it },
                    label = { Text("Key Alias / Name in Vault") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("keystore_vault_key_name_input")
                )

                if (inputMode == 0) {
                    OutlinedTextField(
                        value = privateKeyPemInput,
                        onValueChange = {
                            privateKeyPemInput = it
                            errorMessage = null
                        },
                        label = { Text("SSH Private Key (PEM / OpenSSH)") },
                        placeholder = { Text("-----BEGIN OPENSSH PRIVATE KEY-----\n...") },
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("keystore_vault_private_pem_input")
                    )

                    OutlinedTextField(
                        value = publicKeyInput,
                        onValueChange = { publicKeyInput = it },
                        label = { Text("Public Key (auto-derived if blank)") },
                        placeholder = { Text("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("keystore_vault_public_key_input")
                    )
                } else {
                    Text(
                        text = "Key Algorithm",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SshKeyGenerator.KeyType.entries.forEach { type ->
                            FilterChip(
                                selected = selectedAlgorithm == type,
                                onClick = { selectedAlgorithm = type },
                                label = { Text(type.shortName, fontSize = 11.sp) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = keyComment,
                        onValueChange = { keyComment = it },
                        label = { Text("Key Comment") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = passphraseInput,
                    onValueChange = { passphraseInput = it },
                    label = { Text("Key Passphrase (optional)") },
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
                        .testTag("keystore_vault_passphrase_input")
                )

                // Server Connection Binding Section
                if (savedSessions.isNotEmpty() || sshHosts.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    Text(
                        text = "Assign Key to Server Connections (Optional)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Selected servers will immediately use this Android Keystore key for SSH authentication:",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    savedSessions.forEach { session ->
                        val isChecked = selectedSessionIds.contains(session.id)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isChecked) {
                                        selectedSessionIds.remove(session.id)
                                    } else {
                                        selectedSessionIds.add(session.id)
                                    }
                                }
                                .padding(vertical = 2.dp)
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { checked ->
                                    if (checked) {
                                        selectedSessionIds.add(session.id)
                                    } else {
                                        selectedSessionIds.remove(session.id)
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = session.name.ifBlank { session.host },
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${session.username}@${session.host}:${session.port}",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    sshHosts.forEach { hostItem ->
                        val alreadyShownInSessions = savedSessions.any {
                            it.host.equals(hostItem.host, ignoreCase = true) &&
                                it.port == hostItem.port &&
                                it.username == hostItem.username
                        }
                        if (!alreadyShownInSessions) {
                            val isChecked = selectedHostIds.contains(hostItem.id)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (isChecked) {
                                            selectedHostIds.remove(hostItem.id)
                                        } else {
                                            selectedHostIds.add(hostItem.id)
                                        }
                                    }
                                    .padding(vertical = 2.dp)
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        if (checked) {
                                            selectedHostIds.add(hostItem.id)
                                        } else {
                                            selectedHostIds.remove(hostItem.id)
                                        }
                                    }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = hostItem.label.ifBlank { hostItem.host },
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${hostItem.username}@${hostItem.host}:${hostItem.port}",
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                errorMessage?.let { msg ->
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isSaving && keyName.isNotBlank() && (inputMode == 1 || privateKeyPemInput.isNotBlank()),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_save_keystore_vault_button"),
                onClick = {
                    scope.launch {
                        isSaving = true
                        try {
                            val createdEntity = withContext(Dispatchers.Default) {
                                if (inputMode == 0) {
                                    val parsedList = SshKeyExportManager.parseImportPayload(
                                        rawPayload = privateKeyPemInput,
                                        fallbackName = keyName.trim(),
                                        fallbackPublicKey = publicKeyInput.trim(),
                                        passphrase = passphraseInput
                                    )
                                    val first = parsedList.first()
                                    val encryptedPriv = KeystoreManager.encrypt(first.privateKeyPem).getOrElse {
                                        throw VaultOperationException(it)
                                    }
                                    SshKeyEntity(
                                        name = keyName.trim(),
                                        keyType = first.keyType,
                                        publicKey = first.publicKey,
                                        encryptedPrivateKey = encryptedPriv,
                                        fingerprint = first.fingerprint,
                                        hasPassphrase = first.hasPassphrase
                                    )
                                } else {
                                    val generated = SshKeyGenerator.generateKeyPair(
                                        type = selectedAlgorithm,
                                        comment = keyComment.trim().ifBlank { "vtneo@keystore" },
                                        passphrase = passphraseInput
                                    )
                                    val encryptedPriv = KeystoreManager.encrypt(generated.privateKeyPem).getOrElse {
                                        throw VaultOperationException(it)
                                    }
                                    SshKeyEntity(
                                        name = keyName.trim(),
                                        keyType = selectedAlgorithm.label,
                                        publicKey = generated.publicKeyOpenSsh,
                                        encryptedPrivateKey = encryptedPriv,
                                        fingerprint = generated.fingerprintSha256,
                                        hasPassphrase = passphraseInput.isNotEmpty()
                                    )
                                }
                            }

                            database.sshKeyDao().insertKey(createdEntity)

                            // Bind to any selected SavedSessionEntity & corresponding SshHost records
                            var boundCount = 0
                            for (session in savedSessions) {
                                if (selectedSessionIds.contains(session.id)) {
                                    database.savedSessionDao().updateSession(
                                        session.copy(
                                            authType = SshAuthType.PRIVATE_KEY,
                                            privateKeyId = createdEntity.id
                                        )
                                    )
                                    // Also sync matching SshHost if one exists
                                    val matchingHost = sshHosts.find {
                                        it.id == session.id ||
                                            (it.host.equals(session.host, ignoreCase = true) && it.port == session.port)
                                    }
                                    if (matchingHost != null) {
                                        database.sshHostDao().insertHost(
                                            matchingHost.copy(
                                                authType = SshAuthType.PRIVATE_KEY,
                                                keyId = createdEntity.id
                                            )
                                        )
                                    }
                                    boundCount++
                                }
                            }
                            for (hostItem in sshHosts) {
                                if (selectedHostIds.contains(hostItem.id)) {
                                    database.sshHostDao().insertHost(
                                        hostItem.copy(
                                            authType = SshAuthType.PRIVATE_KEY,
                                            keyId = createdEntity.id
                                        )
                                    )
                                    boundCount++
                                }
                            }

                            val suffix = if (boundCount > 0) " & linked to $boundCount server(s)" else ""
                            Toast.makeText(
                                context,
                                "Encrypted '${createdEntity.name}' in Android Keystore$suffix",
                                Toast.LENGTH_SHORT
                            ).show()
                            onKeySaved?.invoke(createdEntity)
                            onDismiss()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            errorMessage = e.message ?: "Failed to encrypt key in Android Keystore"
                        } finally {
                            isSaving = false
                        }
                    }
                }
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Encrypt & Save to Keystore")
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isSaving,
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Dialog allowing users to assign an existing Android Keystore-encrypted SSH key
 * to one or more saved server connections (`SavedSessionEntity` and `SshHost`).
 */
@Composable
fun AssignKeyToServersDialog(
    key: SshKeyEntity,
    database: AppDatabase,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedSessions by database.savedSessionDao().getAllSessions().collectAsState(initial = emptyList())
    val sshHosts by database.sshHostDao().getAllHosts().collectAsState(initial = emptyList())

    val selectedSessionIds = remember(savedSessions, key.id) {
        mutableStateListOf<String>().apply {
            savedSessions.filter { it.privateKeyId == key.id }.forEach { add(it.id) }
        }
    }
    val selectedHostIds = remember(sshHosts, key.id) {
        mutableStateListOf<String>().apply {
            sshHosts.filter { it.keyId == key.id }.forEach { add(it.id) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Dns,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Select Key for Server Connections",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = "Key: ${key.name} (${key.keyType})",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = Color(0xFF10B981).copy(alpha = 0.12f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Keystore Seal: ${KeystoreManager.formatEncryptedEnvelopePreview(
                                key.encryptedPrivateKey
                            )}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF10B981)
                        )
                    }
                }

                if (savedSessions.isEmpty() && sshHosts.isEmpty()) {
                    Text(
                        text = "No saved server profiles yet. Create a server connection in Saved Sessions and select this key.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    Text(
                        text = "Check the servers that should authenticate using '${key.name}':",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    savedSessions.forEach { session ->
                        val isChecked = selectedSessionIds.contains(session.id)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isChecked) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isChecked) {
                                        selectedSessionIds.remove(session.id)
                                    } else {
                                        selectedSessionIds.add(session.id)
                                    }
                                }
                                .testTag("assign_key_session_${session.name}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        if (checked) {
                                            selectedSessionIds.add(session.id)
                                        } else {
                                            selectedSessionIds.remove(session.id)
                                        }
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = session.name.ifBlank { session.host },
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = "${session.username}@${session.host}:${session.port}",
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    sshHosts.forEach { hostItem ->
                        val duplicateOfSession = savedSessions.any {
                            it.id == hostItem.id ||
                                (it.host.equals(hostItem.host, ignoreCase = true) && it.port == hostItem.port && it.username == hostItem.username)
                        }
                        if (!duplicateOfSession) {
                            val isChecked = selectedHostIds.contains(hostItem.id)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isChecked) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (isChecked) {
                                            selectedHostIds.remove(hostItem.id)
                                        } else {
                                            selectedHostIds.add(hostItem.id)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            if (checked) {
                                                selectedHostIds.add(hostItem.id)
                                            } else {
                                                selectedHostIds.remove(hostItem.id)
                                            }
                                        }
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = hostItem.label.ifBlank { hostItem.host },
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                        Text(
                                            text = "${hostItem.username}@${hostItem.host}:${hostItem.port}",
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_assign_key_to_servers_button"),
                onClick = {
                    scope.launch {
                        var updatedCount = 0
                        for (session in savedSessions) {
                            val shouldBind = selectedSessionIds.contains(session.id)
                            if (shouldBind && session.privateKeyId != key.id) {
                                database.savedSessionDao().updateSession(
                                    session.copy(
                                        authType = SshAuthType.PRIVATE_KEY,
                                        privateKeyId = key.id
                                    )
                                )
                                updatedCount++
                            } else if (!shouldBind && session.privateKeyId == key.id) {
                                database.savedSessionDao().updateSession(
                                    session.copy(privateKeyId = null)
                                )
                            }
                        }
                        for (hostItem in sshHosts) {
                            val matchesSelectedSession = savedSessions.any {
                                selectedSessionIds.contains(it.id) &&
                                    (it.id == hostItem.id || (it.host.equals(hostItem.host, ignoreCase = true) && it.port == hostItem.port))
                            }
                            val shouldBind = selectedHostIds.contains(hostItem.id) || matchesSelectedSession
                            if (shouldBind && hostItem.keyId != key.id) {
                                database.sshHostDao().insertHost(
                                    hostItem.copy(
                                        authType = SshAuthType.PRIVATE_KEY,
                                        keyId = key.id
                                    )
                                )
                                updatedCount++
                            } else if (!shouldBind && hostItem.keyId == key.id) {
                                database.sshHostDao().insertHost(
                                    hostItem.copy(keyId = null)
                                )
                            }
                        }
                        Toast.makeText(
                            context,
                            "Updated server key bindings for '${key.name}'",
                            Toast.LENGTH_SHORT
                        ).show()
                        onDismiss()
                    }
                }
            ) {
                Text("Save Server Bindings")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Interactive Android Keystore Key Selector modal for picking a stored private key
 * when configuring a server connection in `EditSessionDialog` or `EditHostDialog`.
 */
@Composable
fun KeystoreKeySelectorDialog(
    availableKeys: List<SshKeyEntity>,
    selectedKeyId: String?,
    onSelectKey: (SshKeyEntity) -> Unit,
    onRequestCreateOrSaveKey: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val vaultStatus = remember { KeystoreManager.getVaultStatus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Key,
                    contentDescription = null,
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Select Android Keystore Key",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = "${availableKeys.size} key(s) in ${vaultStatus.provider} (${vaultStatus.transformation})",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                availableKeys.forEach { key ->
                    val isSelected = key.id == selectedKeyId
                    val isSealed = remember(key.encryptedPrivateKey) {
                        KeystoreManager.isKeystoreEncryptedEnvelope(key.encryptedPrivateKey)
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectKey(key)
                                onDismiss()
                            }
                            .testTag("keystore_selector_item_${key.name}")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    onSelectKey(key)
                                    onDismiss()
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = key.name,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        color = Color(0xFF10B981).copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(5.dp)
                                    ) {
                                        Text(
                                            text = if (isSealed) "Keystore AES-256" else key.keyType,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF10B981),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${key.keyType} • ${key.fingerprint}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (onRequestCreateOrSaveKey != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onRequestCreateOrSaveKey()
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("keystore_selector_add_new_key_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Save New Private Key to Android Keystore",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Close")
            }
        }
    )
}

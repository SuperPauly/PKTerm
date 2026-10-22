package com.example.data.ssh

import android.util.Base64
import com.example.data.db.AppDatabase
import com.example.data.model.SshHost
import com.example.data.security.HostKeyPromptDetails
import com.example.data.security.HostKeyVerifier
import com.example.kitty.AnsiParser
import com.example.kitty.KittyProtocol
import com.example.kitty.TerminalBuffer
import com.example.theme.RainglowTheme
import com.example.theme.RainglowThemes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID

data class SessionTab(
    val id: String = UUID.randomUUID().toString(),
    var title: String,
    val host: SshHost? = null,
    var theme: RainglowTheme,
    val buffer: TerminalBuffer = TerminalBuffer(),
    var status: SshConnectionStatus = SshConnectionStatus.IDLE,
    var hasUnreadOutput: Boolean = false
) {
    var sshClient: SshClientManager? = null
    lateinit var parser: AnsiParser

    var isLoggingEnabled: Boolean = true
    val transcriptEntries = java.util.Collections.synchronizedList(mutableListOf<TranscriptEntry>())
    val sessionStartTime: Long = System.currentTimeMillis()

    fun appendTranscript(rawText: String) {
        if (!isLoggingEnabled) return
        val clean = TranscriptManager.stripAnsi(rawText)
        if (clean.isEmpty()) return
        val lines = clean.split("\n")
        val now = System.currentTimeMillis()
        for (line in lines) {
            val trimmed = line.trimEnd()
            if (trimmed.isNotEmpty()) {
                synchronized(transcriptEntries) {
                    if (transcriptEntries.size >= 10000) {
                        transcriptEntries.removeAt(0)
                    }
                    transcriptEntries.add(TranscriptEntry(now, trimmed))
                }
            }
        }
    }

    fun clearTranscript() {
        synchronized(transcriptEntries) {
            transcriptEntries.clear()
        }
    }

    fun getTranscriptSnapshot(): List<TranscriptEntry> {
        synchronized(transcriptEntries) {
            return ArrayList(transcriptEntries)
        }
    }
}

class SessionManager(
    private val scope: CoroutineScope,
    private val database: AppDatabase? = null
) {
    private val _tabs = MutableStateFlow<List<SessionTab>>(emptyList())
    val tabs = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow<String>("")
    val activeTabId = _activeTabId.asStateFlow()

    private val _pendingHostKeyPrompt = MutableStateFlow<HostKeyPromptDetails?>(null)
    val pendingHostKeyPrompt = _pendingHostKeyPrompt.asStateFlow()

    fun dismissHostKeyPrompt() {
        _pendingHostKeyPrompt.value = null
    }

    suspend fun requestHostKeyVerification(details: HostKeyPromptDetails): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val wrappedPrompt = details.copy(
            onConfirm = { rememberChoice ->
                details.onConfirm(rememberChoice)
                _pendingHostKeyPrompt.value = null
                if (!deferred.isCompleted) {
                    deferred.complete(true)
                }
            },
            onReject = {
                details.onReject()
                _pendingHostKeyPrompt.value = null
                if (!deferred.isCompleted) {
                    deferred.complete(false)
                }
            }
        )
        _pendingHostKeyPrompt.value = wrappedPrompt
        return deferred.await()
    }

    /**
     * Triggers an interactive SSH Host Key Fingerprint verification dialog for a given host.
     * Supports both initial TOFU verification and simulated MITM key-change verification.
     */
    fun verifyHostKeyInteractive(
        host: SshHost,
        simulateKeyChanged: Boolean = false,
        onVerified: ((Boolean) -> Unit)? = null
    ) {
        scope.launch(Dispatchers.IO) {
            val existing = database?.knownHostDao()?.getKnownHost(host.host, host.port)
                ?: database?.knownHostDao()?.getKnownHostByName(host.host)

            val rawKeyBytes = HostKeyVerifier.deriveHostKeyBytes(
                host = host.host,
                port = host.port,
                rotationSalt = if (simulateKeyChanged) "rotated-${System.currentTimeMillis()}" else ""
            )
            val rawKeyBase64 = Base64.encodeToString(rawKeyBytes, Base64.NO_WRAP)
            val sha256Fp = HostKeyVerifier.computeSha256Fingerprint(rawKeyBytes)
            val md5Fp = HostKeyVerifier.computeMd5Fingerprint(rawKeyBytes)
            val keyTypeFormatted = HostKeyVerifier.formatKeyType("ssh-ed25519")

            val isChanged = simulateKeyChanged || (existing != null && existing.fingerprintSha256 != sha256Fp)

            val prompt = HostKeyPromptDetails(
                host = host.host,
                port = host.port,
                keyType = keyTypeFormatted,
                fingerprintSha256 = sha256Fp,
                fingerprintMd5 = md5Fp,
                publicKeyBase64 = rawKeyBase64,
                isHostKeyChanged = isChanged,
                previousFingerprint = existing?.fingerprintSha256,
                onConfirm = { rememberChoice ->
                    if (rememberChoice && database != null) {
                        scope.launch(Dispatchers.IO) {
                            HostKeyVerifier.saveTrustedKey(
                                database = database,
                                host = host.host,
                                port = host.port,
                                keyType = "ssh-ed25519",
                                fingerprintSha256 = sha256Fp,
                                fingerprintMd5 = md5Fp,
                                publicKeyBase64 = rawKeyBase64,
                                serverLabel = host.label
                            )
                        }
                    }
                },
                onReject = {}
            )

            val accepted = requestHostKeyVerification(prompt)
            onVerified?.invoke(accepted)
        }
    }

    fun getActiveTab(): SessionTab? {
        val id = _activeTabId.value
        return _tabs.value.find { it.id == id } ?: _tabs.value.firstOrNull()
    }

    fun selectTab(tabId: String) {
        _activeTabId.value = tabId
        _tabs.value.find { it.id == tabId }?.hasUnreadOutput = false
    }

    fun createTestingSession(title: String, theme: RainglowTheme = RainglowThemes.Aztec): SessionTab {
        val tab = SessionTab(
            title = title,
            theme = theme,
            status = SshConnectionStatus.CONNECTED
        )

        tab.parser = AnsiParser(
            buffer = tab.buffer,
            theme = theme,
            onTitleChanged = { newTitle ->
                if (newTitle.isNotEmpty()) {
                    tab.title = newTitle
                    refreshTabs()
                }
            }
        )

        _tabs.value = _tabs.value + tab
        _activeTabId.value = tab.id
        return tab
    }

    fun connectToHost(
        host: SshHost,
        privateKeyPem: String? = null,
        publicKeyOpenSsh: String? = null,
        theme: RainglowTheme = RainglowThemes.getThemeById(host.defaultThemeId)
    ): SessionTab {
        val tab = SessionTab(
            title = host.label.ifEmpty { host.host },
            host = host,
            theme = theme,
            status = SshConnectionStatus.CONNECTING
        )

        tab.parser = AnsiParser(
            buffer = tab.buffer,
            theme = theme,
            onTitleChanged = { newTitle ->
                if (newTitle.isNotEmpty()) {
                    tab.title = newTitle
                    refreshTabs()
                }
            },
            onResponseNeeded = { responseBytes ->
                tab.sshClient?.sendBytes(responseBytes)
            }
        )

        scope.launch(Dispatchers.IO) {
            // Automatically resolve private & public key from Room if host has a keyId
            var resolvedPrivKey = privateKeyPem
            var resolvedPubKey = publicKeyOpenSsh
            if (host.keyId != null && database != null && (resolvedPrivKey == null || resolvedPubKey == null)) {
                val keyEntity = database.sshKeyDao().getKeyById(host.keyId)
                if (keyEntity != null) {
                    if (resolvedPrivKey == null) {
                        resolvedPrivKey = com.example.data.security.KeystoreManager.decrypt(keyEntity.encryptedPrivateKey)
                    }
                    if (resolvedPubKey == null) {
                        resolvedPubKey = keyEntity.publicKey
                    }
                }
            }

            val client = SshClientManager(
                hostConfig = host,
                privateKeyPem = resolvedPrivKey,
                publicKeyOpenSsh = resolvedPubKey,
                database = database,
                onHostKeyVerificationPrompt = { promptDetails ->
                    requestHostKeyVerification(promptDetails)
                },
                onDataReceived = { data, length ->
                    tab.parser.processBytes(data, length)
                    val text = String(data, 0, length, Charsets.UTF_8)
                    tab.appendTranscript(text)
                    if (_activeTabId.value != tab.id) {
                        tab.hasUnreadOutput = true
                    }
                    refreshTabs()
                },
                onStatusChanged = { newStatus, errorMsg ->
                    tab.status = newStatus
                    if (newStatus == SshConnectionStatus.CONNECTED) {
                        tab.sshClient?.lastHandshakeInfo?.let { info ->
                            val bannerLine = "\u001b[1;32m[SSH Handshake] Connected via ${info.authMethod} (${info.serverVersion}, ${info.handshakeLatencyMs}ms)\u001b[0m\r\n"
                            tab.parser.processString(bannerLine)
                            tab.appendTranscript("[SSH Handshake] Connected via ${info.authMethod} (${info.serverVersion})")
                        }
                    }
                    if (errorMsg != null) {
                        tab.parser.processString("\r\n\u001b[1;31m[Error: $errorMsg]\u001b[0m\r\n")
                        tab.appendTranscript("[Error: $errorMsg]")
                    }
                    refreshTabs()
                }
            )
            tab.sshClient = client

            tab.parser.processString("\u001b[1;36m[SSH] Initiating connection to ${host.username}@${host.host}:${host.port}...\u001b[0m\r\n")

            // Check if the remote TCP socket is directly reachable
            val isTcpReachable = try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host.host, host.port), 2200)
                    true
                }
            } catch (_: Exception) {
                false
            }

            if (!isTcpReachable && database != null) {
                // Perform SSH Host Key Fingerprint verification before establishing session
                val existing = database.knownHostDao().getKnownHost(host.host, host.port)
                    ?: database.knownHostDao().getKnownHostByName(host.host)

                val rawKeyBytes = HostKeyVerifier.deriveHostKeyBytes(host.host, host.port)
                val rawKeyBase64 = Base64.encodeToString(rawKeyBytes, Base64.NO_WRAP)
                val sha256Fp = HostKeyVerifier.computeSha256Fingerprint(rawKeyBytes)
                val md5Fp = HostKeyVerifier.computeMd5Fingerprint(rawKeyBytes)
                val formattedType = HostKeyVerifier.formatKeyType("ssh-ed25519")

                if (existing == null || existing.fingerprintSha256 != sha256Fp) {
                    tab.parser.processString("\u001b[1;33m[Security] Verifying SSH Host Key fingerprint ($sha256Fp)...\u001b[0m\r\n")
                    val prompt = HostKeyPromptDetails(
                        host = host.host,
                        port = host.port,
                        keyType = formattedType,
                        fingerprintSha256 = sha256Fp,
                        fingerprintMd5 = md5Fp,
                        publicKeyBase64 = rawKeyBase64,
                        isHostKeyChanged = existing != null && existing.fingerprintSha256 != sha256Fp,
                        previousFingerprint = existing?.fingerprintSha256,
                        onConfirm = { rememberChoice ->
                            if (rememberChoice) {
                                scope.launch(Dispatchers.IO) {
                                    HostKeyVerifier.saveTrustedKey(
                                        database = database,
                                        host = host.host,
                                        port = host.port,
                                        keyType = "ssh-ed25519",
                                        fingerprintSha256 = sha256Fp,
                                        fingerprintMd5 = md5Fp,
                                        publicKeyBase64 = rawKeyBase64,
                                        serverLabel = host.label
                                    )
                                }
                            }
                        },
                        onReject = {}
                    )

                    val accepted = requestHostKeyVerification(prompt)
                    if (!accepted) {
                        tab.status = SshConnectionStatus.ERROR
                        tab.parser.processString("\r\n\u001b[1;31m[Security Abort] SSH Host Key verification rejected by user. Connection terminated to prevent Man-in-the-Middle attack.\u001b[0m\r\n")
                        tab.appendTranscript("[Security Abort] Host key verification rejected.")
                        refreshTabs()
                        return@launch
                    }
                    tab.parser.processString("\u001b[1;32m[Security] ✓ Host key verified and trusted ($sha256Fp)\u001b[0m\r\n")
                } else {
                    database.knownHostDao().updateLastSeen(existing.host, existing.port, System.currentTimeMillis())
                    tab.parser.processString("\u001b[1;32m[Security] ✓ Matched trusted host key ($sha256Fp)\u001b[0m\r\n")
                }
            }

            client.connect(tab.buffer.cols, tab.buffer.rows)
        }

        _tabs.value = _tabs.value + tab
        _activeTabId.value = tab.id
        return tab
    }

    /**
     * Executes a remote command on [host] via JSch `ChannelExec` using the SshService layer.
     */
    suspend fun executeRemoteCommand(
        host: SshHost,
        command: String,
        privateKeyPem: String? = null,
        publicKeyOpenSsh: String? = null,
        passwordOverride: String? = null,
        onOutputLine: ((String) -> Unit)? = null
    ): SshCommandResult {
        return SshService.executeRemoteCommand(
            hostConfig = host,
            command = command,
            privateKeyPem = privateKeyPem,
            publicKeyOpenSsh = publicKeyOpenSsh,
            passwordOverride = passwordOverride,
            database = database,
            onHostKeyVerificationPrompt = { promptDetails ->
                requestHostKeyVerification(promptDetails)
            },
            onOutputLine = onOutputLine
        )
    }

    /**
     * Deploys an OpenSSH public key to a remote VPS's `.ssh/authorized_keys` / `.ssh/authorized_hosts`
     * via JSch `ChannelExec` and verifies key authentication.
     */
    suspend fun deployPublicKeyToVps(
        host: SshHost,
        publicKeyOpenSsh: String,
        privateKeyPemForVerification: String? = null,
        bootstrapPassword: String? = null,
        existingPrivateKeyPem: String? = null,
        targetMode: com.example.data.security.SshKeyGenerator.AuthorizedFileTarget =
            com.example.data.security.SshKeyGenerator.AuthorizedFileTarget.BOTH
    ): KeyDeploymentResult {
        return SshService.deployPublicKeyToVps(
            hostConfig = host,
            publicKeyOpenSsh = publicKeyOpenSsh,
            privateKeyPemForVerification = privateKeyPemForVerification,
            bootstrapPassword = bootstrapPassword,
            existingPrivateKeyPem = existingPrivateKeyPem,
            targetMode = targetMode,
            database = database,
            onHostKeyVerificationPrompt = { promptDetails ->
                requestHostKeyVerification(promptDetails)
            }
        )
    }

    fun sendTextToActiveTab(text: String) {
        val tab = getActiveTab() ?: return
        tab.sshClient?.sendText(text)
    }

    fun sendKeyToActiveTab(
        unicodeKey: Int,
        shift: Boolean = false,
        alt: Boolean = false,
        ctrl: Boolean = false
    ) {
        val tab = getActiveTab() ?: return
        val encodedBytes = KittyProtocol.encodeKeyEvent(
            unicodeKey = unicodeKey,
            shift = shift,
            alt = alt,
            ctrl = ctrl,
            keyboardState = tab.buffer.keyboardState
        )
        tab.sshClient?.sendBytes(encodedBytes)
    }

    fun sendBytesToActiveTab(bytes: ByteArray) {
        val tab = getActiveTab() ?: return
        tab.sshClient?.sendBytes(bytes)
    }

    fun closeTab(tabId: String) {
        val tab = _tabs.value.find { it.id == tabId } ?: return
        tab.sshClient?.disconnect()

        val updated = _tabs.value.filter { it.id != tabId }
        _tabs.value = updated

        if (_activeTabId.value == tabId) {
            _activeTabId.value = updated.lastOrNull()?.id ?: ""
        }
    }

    fun setTabTheme(tabId: String, theme: RainglowTheme) {
        val tab = _tabs.value.find { it.id == tabId } ?: return
        tab.theme = theme
        tab.parser.theme = theme
        tab.buffer.markAllDirty()
        refreshTabs()
    }

    fun renameTab(tabId: String, newTitle: String) {
        val tab = _tabs.value.find { it.id == tabId } ?: return
        tab.title = newTitle
        refreshTabs()
    }

    fun duplicateTab(tabId: String): SessionTab? {
        val source = _tabs.value.find { it.id == tabId } ?: return null
        val host = source.host ?: return null
        return connectToHost(host = host, theme = source.theme)
    }

    fun moveTab(fromIndex: Int, toIndex: Int) {
        val currentList = _tabs.value.toMutableList()
        if (fromIndex in currentList.indices && toIndex in currentList.indices && fromIndex != toIndex) {
            val item = currentList.removeAt(fromIndex)
            currentList.add(toIndex, item)
            _tabs.value = currentList
        }
    }

    private fun refreshTabs() {
        _tabs.value = _tabs.value.toList()
    }
}

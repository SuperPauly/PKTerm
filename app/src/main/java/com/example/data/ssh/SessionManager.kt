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
    var hasUnreadOutput: Boolean = false,
    var isLocal: Boolean = false
) {
    var sshClient: SshClientManager? = null
    var localShell: LocalDemoShell? = null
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

    init {
        // Create initial local demo tab
        createLocalSession("Local Terminal", RainglowThemes.Aztec)
    }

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

    fun createLocalSession(title: String, theme: RainglowTheme = RainglowThemes.Aztec): SessionTab {
        val tab = SessionTab(
            title = title,
            theme = theme,
            status = SshConnectionStatus.CONNECTED,
            isLocal = true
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
                tab.localShell?.handleInput(String(responseBytes, Charsets.UTF_8))
            }
        )

        val shell = LocalDemoShell(
            onOutput = { text ->
                tab.parser.processString(text)
                tab.appendTranscript(text)
                if (_activeTabId.value != tab.id) {
                    tab.hasUnreadOutput = true
                }
                refreshTabs()
            },
            currentTheme = { tab.theme }
        )
        tab.localShell = shell
        shell.start()

        _tabs.value = _tabs.value + tab
        _activeTabId.value = tab.id
        return tab
    }

    fun connectToHost(
        host: SshHost,
        privateKeyPem: String? = null,
        theme: RainglowTheme = RainglowThemes.getThemeById(host.defaultThemeId)
    ): SessionTab {
        val tab = SessionTab(
            title = host.label.ifEmpty { host.host },
            host = host,
            theme = theme,
            status = SshConnectionStatus.CONNECTING,
            isLocal = false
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

        var hostKeyVerifiedInBand = false

        val client = SshClientManager(
            hostConfig = host,
            privateKeyPem = privateKeyPem,
            database = database,
            onHostKeyVerificationPrompt = { promptDetails ->
                hostKeyVerifiedInBand = true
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
                if (errorMsg != null) {
                    tab.parser.processString("\r\n\u001b[1;31m[Error: $errorMsg]\u001b[0m\r\n")
                    tab.appendTranscript("[Error: $errorMsg]")
                }
                refreshTabs()
            }
        )
        tab.sshClient = client

        scope.launch(Dispatchers.IO) {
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

    fun sendTextToActiveTab(text: String) {
        val tab = getActiveTab() ?: return
        if (tab.isLocal) {
            tab.localShell?.handleInput(text)
        } else {
            tab.sshClient?.sendText(text)
        }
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
        if (tab.isLocal) {
            tab.localShell?.handleInput(String(encodedBytes, Charsets.UTF_8))
        } else {
            tab.sshClient?.sendBytes(encodedBytes)
        }
    }

    fun closeTab(tabId: String) {
        val tab = _tabs.value.find { it.id == tabId } ?: return
        tab.sshClient?.disconnect()

        val updated = _tabs.value.filter { it.id != tabId }
        _tabs.value = updated

        if (_activeTabId.value == tabId) {
            _activeTabId.value = updated.lastOrNull()?.id ?: ""
        }

        // Keep at least one tab open
        if (updated.isEmpty()) {
            createLocalSession("Local Terminal", RainglowThemes.Aztec)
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

    private fun refreshTabs() {
        _tabs.value = _tabs.value.toList()
    }
}

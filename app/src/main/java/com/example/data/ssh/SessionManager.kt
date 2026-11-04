package com.example.data.ssh

import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.UUID

class SessionTab(
    val id: String = UUID.randomUUID().toString(),
    title: String,
    val defaultTitle: String = title,
    val host: SshHost? = null,
    theme: RainglowTheme,
    val buffer: TerminalBuffer = TerminalBuffer(),
    status: SshConnectionStatus = SshConnectionStatus.IDLE,
    hasUnreadOutput: Boolean = false
) {
    var title: String by mutableStateOf(title)
    var theme: RainglowTheme by mutableStateOf(theme)
    var status: SshConnectionStatus by mutableStateOf(status)
    var hasUnreadOutput: Boolean by mutableStateOf(hasUnreadOutput)

    var sshClient: SshClientManager? = null
    var localProcess: Process? = null
    var localStdinSink: ((ByteArray) -> Unit)? = null
    lateinit var parser: AnsiParser

    fun isParserInitialized(): Boolean = ::parser.isInitialized

    val reconnectController: SshReconnectController = SshReconnectController()
    var reconnectJob: kotlinx.coroutines.Job? = null

    @Volatile
    var userInitiatedClose: Boolean = false

    private val _portForwards = MutableStateFlow<List<PortForwardRule>>(emptyList())
    val portForwards = _portForwards.asStateFlow()

    fun updatePortForwards(rules: List<PortForwardRule>) {
        _portForwards.value = rules.toList()
    }

    @Volatile
    var requestedPtyDimensions: PtyDimensions? = null
        private set

    fun updatePtySize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        if (cols <= 0 || rows <= 0) return
        requestedPtyDimensions = PtyDimensions(cols, rows, widthPx, heightPx)
        sshClient?.resizePty(cols, rows, widthPx, heightPx)
    }

    @Volatile
    var isLoggingEnabled: Boolean = true
    val transcriptEntries = java.util.Collections.synchronizedList(mutableListOf<TranscriptEntry>())
    val sessionStartTime: Long = System.currentTimeMillis()

    // Background worker scope & channel for non-blocking asynchronous transcript indexing
    private val transcriptScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val transcriptChannel = Channel<String>(Channel.UNLIMITED)

    // Flow-based stdin input pipeline that debounces rapid keyboard events and translates Enter to \r
    @Volatile
    var lastDispatchedStdinBytes: ByteArray = ByteArray(0)
        private set

    val stdinFlow = TerminalStdinFlow(
        scope = transcriptScope,
        coalesceWindowMs = 4L,
        keyboardStateProvider = { buffer.keyboardState },
        onDispatchBytes = { bytes ->
            lastDispatchedStdinBytes = bytes
            val sink = localStdinSink
            if (sink != null) {
                sink(bytes)
            } else {
                sshClient?.sendBytes(bytes)
            }
        }
    )

    init {
        transcriptScope.launch {
            for (rawChunk in transcriptChannel) {
                processTranscriptChunkInternal(rawChunk)
            }
        }
    }

    /**
     * Non-blocking asynchronous transcript enqueue called from the hot SSH stdout/stderr reader thread.
     */
    fun appendTranscriptAsync(data: ByteArray, length: Int) {
        if (!isLoggingEnabled || length <= 0) return
        val rawText = String(data, 0, length, Charsets.UTF_8)
        transcriptChannel.trySend(rawText)
    }

    /**
     * Synchronous transcript append for direct callers and unit tests.
     */
    fun appendTranscript(rawText: String) {
        if (!isLoggingEnabled || rawText.isEmpty()) return
        processTranscriptChunkInternal(rawText)
    }

    private fun processTranscriptChunkInternal(rawText: String) {
        if (!isLoggingEnabled) return
        val clean = TranscriptManager.stripAnsi(rawText)
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        var lineStart = 0
        val len = clean.length
        while (lineStart < len) {
            var lineEnd = clean.indexOf('\n', lineStart)
            if (lineEnd == -1) lineEnd = len
            var trimmedEnd = lineEnd
            while (trimmedEnd > lineStart && clean[trimmedEnd - 1] <= ' ') {
                trimmedEnd--
            }
            if (trimmedEnd > lineStart) {
                val lineStr = clean.substring(lineStart, trimmedEnd)
                synchronized(transcriptEntries) {
                    if (transcriptEntries.size >= 10000) {
                        transcriptEntries.removeAt(0)
                    }
                    transcriptEntries.add(TranscriptEntry(now, lineStr))
                    Unit
                }
            }
            lineStart = lineEnd + 1
        }
    }

    fun clearTranscript() {
        while (transcriptChannel.tryReceive().isSuccess) {
            // Drain queued chunks
        }
        synchronized(transcriptEntries) {
            transcriptEntries.clear()
        }
    }

    fun getTranscriptSnapshot(): List<TranscriptEntry> {
        // Flush any queued async chunks before returning snapshot
        while (true) {
            val pending = transcriptChannel.tryReceive().getOrNull() ?: break
            processTranscriptChunkInternal(pending)
        }
        synchronized(transcriptEntries) {
            return ArrayList(transcriptEntries)
        }
    }

    fun closeResources() {
        reconnectJob?.cancel()
        reconnectJob = null
        localStdinSink = null
        runCatching { localProcess?.destroy() }.let {}
        localProcess = null
        stdinFlow.close()
        buffer.close()
        transcriptChannel.close()
        transcriptScope.cancel()
    }
}

class SessionManager(
    private val scope: CoroutineScope,
    private val database: AppDatabase? = null,
    private val appContext: android.content.Context? = null
) {
    private val _tabs = MutableStateFlow<List<SessionTab>>(emptyList())
    val tabs = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow<String>("")
    val activeTabId = _activeTabId.asStateFlow()

    private val _pendingHostKeyPrompt = MutableStateFlow<HostKeyPromptDetails?>(null)
    val pendingHostKeyPrompt = _pendingHostKeyPrompt.asStateFlow()

    private val _notificationPermissionPromptTrigger = MutableStateFlow(0L)
    val notificationPermissionPromptTrigger = _notificationPermissionPromptTrigger.asStateFlow()

    val reconnectionManager = SshReconnectionManager(scope = scope)

    init {
        registerNetworkCallbackIfPossible()
    }

    private fun registerNetworkCallbackIfPossible() {
        val ctx = appContext ?: return
        reconnectionManager.registerAndroidNetworkMonitor(
            context = ctx,
            tabsProvider = { _tabs.value },
            onTriggerReconnect = { tab, delayMs ->
                scheduleTabReconnectLoop(tab, overrideDelayMs = delayMs)
            },
            onRefresh = { refreshTabs() }
        )
    }

    private fun triggerNotificationPermissionCheckOnSessionInit() {
        _notificationPermissionPromptTrigger.value = System.currentTimeMillis()
        appContext?.let { ctx ->
            com.example.ui.terminal.OscNotificationMonitorService.startServiceIfNeeded(ctx)
        }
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
        val tab = _tabs.value.find { it.id == tabId }
        if (tab != null) {
            tab.buffer.oscState.markTasks7501Seen()
            if (tab.hasUnreadOutput) {
                tab.hasUnreadOutput = false
                refreshTabs()
            }
        }
    }

    fun createTestingSession(title: String, theme: RainglowTheme = RainglowThemes.Aztec): SessionTab {
        triggerNotificationPermissionCheckOnSessionInit()

        val tab = SessionTab(
            title = title,
            theme = theme,
            status = SshConnectionStatus.CONNECTED
        )

        tab.parser = AnsiParser(
            buffer = tab.buffer,
            theme = theme,
            onTitleChanged = { newTitle ->
                val resolvedTitle = newTitle.ifEmpty { tab.defaultTitle }
                if (tab.title != resolvedTitle) {
                    tab.title = resolvedTitle
                    refreshTabs()
                }
            },
            onBell = {
                appContext?.let { ctx ->
                    com.example.ui.terminal.TerminalSoundPlayer.onTerminalBell(ctx)
                }
            },
            onOscNotification = { oscCode, notifTitle, notifMsg, uri, clip ->
                val isError = oscCode == 7501 && (notifTitle.contains("Error", ignoreCase = true) || notifTitle.contains("Input Needed", ignoreCase = true)) ||
                    (oscCode == 133 && notifTitle.contains("Failed", ignoreCase = true))
                val isCompletion = (oscCode == 133 && notifTitle.contains("Completed", ignoreCase = true)) ||
                    (oscCode == 7501 && notifTitle.contains("Completed", ignoreCase = true))
                com.example.ui.terminal.OscNotificationMonitorService.emitSessionOscEvent(
                    appContext,
                    com.example.ui.terminal.TerminalOscNotification(
                        oscCode = oscCode,
                        title = notifTitle,
                        message = notifMsg,
                        uri = uri,
                        clipboardText = clip,
                        sessionTitle = tab.title,
                        tabId = tab.id,
                        isErrorState = isError,
                        isTaskCompletion = isCompletion
                    )
                )
            }
        )

        _tabs.value = _tabs.value + tab
        _activeTabId.value = tab.id
        syncKeepAliveService()
        return tab
    }

    private fun isLocalEmbeddedLinuxHost(host: SshHost): Boolean = (host.host == "127.0.0.1" || host.host.equals("localhost", ignoreCase = true)) &&
        host.port == com.example.data.linux.EmbeddedLinuxManager.DEFAULT_SSH_PORT

    fun connectToHost(
        host: SshHost,
        privateKeyPem: String? = null,
        publicKeyOpenSsh: String? = null,
        theme: RainglowTheme = RainglowThemes.getThemeById(host.defaultThemeId)
    ): SessionTab {
        if (isLocalEmbeddedLinuxHost(host)) {
            return connectLocalEmbeddedLinux(port = host.port, theme = theme)
        }
        triggerNotificationPermissionCheckOnSessionInit()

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
                val resolvedTitle = newTitle.ifEmpty { tab.defaultTitle }
                if (tab.title != resolvedTitle) {
                    tab.title = resolvedTitle
                    refreshTabs()
                }
            },
            onBell = {
                appContext?.let { ctx ->
                    com.example.ui.terminal.TerminalSoundPlayer.onTerminalBell(ctx)
                }
            },
            onOscNotification = { oscCode, notifTitle, notifMsg, uri, clip ->
                val isError = oscCode == 7501 && (notifTitle.contains("Error", ignoreCase = true) || notifTitle.contains("Input Needed", ignoreCase = true)) ||
                    (oscCode == 133 && notifTitle.contains("Failed", ignoreCase = true))
                val isCompletion = (oscCode == 133 && notifTitle.contains("Completed", ignoreCase = true)) ||
                    (oscCode == 7501 && notifTitle.contains("Completed", ignoreCase = true))
                com.example.ui.terminal.OscNotificationMonitorService.emitSessionOscEvent(
                    appContext,
                    com.example.ui.terminal.TerminalOscNotification(
                        oscCode = oscCode,
                        title = notifTitle,
                        message = notifMsg,
                        uri = uri,
                        clipboardText = clip,
                        sessionTitle = tab.title,
                        tabId = tab.id,
                        isErrorState = isError,
                        isTaskCompletion = isCompletion
                    )
                )
            },
            onResponseNeeded = { responseBytes ->
                tab.sshClient?.sendBytes(responseBytes)
            }
        )

        launchSshConnectionForTab(tab, host, privateKeyPem, publicKeyOpenSsh, isReconnect = false)

        _tabs.value = _tabs.value + tab
        _activeTabId.value = tab.id
        syncKeepAliveService()
        return tab
    }

    /**
     * Boots the embedded Alpine Linux container via [com.example.data.linux.EmbeddedLinuxManager],
     * ensures `bash` and `dropbear` are installed, starts the local Dropbear SSH daemon on
     * `127.0.0.1:[port]`, waits for the port to accept connections, and connects JSch to
     * `root@127.0.0.1:[port]` with an empty password.
     */
    fun connectLocalEmbeddedLinux(
        port: Int = com.example.data.linux.EmbeddedLinuxManager.DEFAULT_SSH_PORT,
        theme: RainglowTheme = RainglowThemes.Aztec
    ): SessionTab {
        triggerNotificationPermissionCheckOnSessionInit()

        val localHost = SshHost(
            id = "embedded-alpine-linux-$port",
            label = "Local Linux (127.0.0.1:$port)",
            host = "127.0.0.1",
            port = port,
            username = "root",
            authType = com.example.data.model.SshAuthType.PASSWORD,
            encryptedSecret = "",
            defaultThemeId = theme.id
        )

        val tab = SessionTab(
            title = localHost.label,
            host = localHost,
            theme = theme,
            status = SshConnectionStatus.CONNECTING
        )

        tab.parser = AnsiParser(
            buffer = tab.buffer,
            theme = theme,
            onTitleChanged = { newTitle ->
                val resolvedTitle = newTitle.ifEmpty { tab.defaultTitle }
                if (tab.title != resolvedTitle) {
                    tab.title = resolvedTitle
                    refreshTabs()
                }
            },
            onBell = {
                appContext?.let { ctx ->
                    com.example.ui.terminal.TerminalSoundPlayer.onTerminalBell(ctx)
                }
            },
            onOscNotification = { oscCode, notifTitle, notifMsg, uri, clip ->
                val isError = oscCode == 7501 && (notifTitle.contains("Error", ignoreCase = true) || notifTitle.contains("Input Needed", ignoreCase = true)) ||
                    (oscCode == 133 && notifTitle.contains("Failed", ignoreCase = true))
                val isCompletion = (oscCode == 133 && notifTitle.contains("Completed", ignoreCase = true)) ||
                    (oscCode == 7501 && notifTitle.contains("Completed", ignoreCase = true))
                com.example.ui.terminal.OscNotificationMonitorService.emitSessionOscEvent(
                    appContext,
                    com.example.ui.terminal.TerminalOscNotification(
                        oscCode = oscCode,
                        title = notifTitle,
                        message = notifMsg,
                        uri = uri,
                        clipboardText = clip,
                        sessionTitle = tab.title,
                        tabId = tab.id,
                        isErrorState = isError,
                        isTaskCompletion = isCompletion
                    )
                )
            },
            onResponseNeeded = { responseBytes ->
                tab.sshClient?.sendBytes(responseBytes)
            }
        )

        _tabs.value = _tabs.value + tab
        _activeTabId.value = tab.id
        syncKeepAliveService()

        val ctx = appContext
        if (ctx == null) {
            launchSshConnectionForTab(tab, localHost, isReconnect = false)
            return tab
        }

        scope.launch(Dispatchers.IO) {
            val linuxManager = com.example.data.linux.EmbeddedLinuxManager.getInstance(ctx)
            fun emitBootLine(msg: String) {
                val formatted = "\u001b[38;5;39m[EmbeddedLinux]\u001b[0m $msg\r\n"
                val bytes = formatted.toByteArray(Charsets.UTF_8)
                tab.parser.processBytes(bytes, bytes.size)
            }

            emitBootLine("Initializing Alpine Linux aarch64 container (W^X nativeLibDir)...")
            val initResult = linuxManager.initEnvironment { progress ->
                emitBootLine(progress)
            }
            if (initResult.isFailure) {
                val err = initResult.exceptionOrNull()?.message ?: "Unknown rootfs extraction error"
                emitBootLine("\u001b[31mError initializing environment: $err\u001b[0m")
                tab.status = SshConnectionStatus.ERROR
                refreshTabs()
                return@launch
            }

            val pkgResult = linuxManager.ensureSshAndBashInstalled { progress ->
                emitBootLine(progress)
            }
            if (pkgResult.isFailure) {
                val err = pkgResult.exceptionOrNull()?.message ?: "Unknown package setup error"
                emitBootLine("\u001b[31mError installing bash/dropbear: $err\u001b[0m")
                tab.status = SshConnectionStatus.ERROR
                refreshTabs()
                return@launch
            }

            val daemonResult = linuxManager.startSshDaemon(port)
            val ready = if (daemonResult.isSuccess) {
                emitBootLine("Waiting for Dropbear SSH server on 127.0.0.1:$port...")
                linuxManager.waitForPortReady(port = port, timeoutMs = 8_000L)
            } else {
                false
            }

            if (ready) {
                emitBootLine("Connecting SSH client to root@127.0.0.1:$port...")
                launchSshConnectionForTab(tab, localHost, isReconnect = false)
            } else {
                emitBootLine("Attaching direct local Alpine Linux shell session...")
                attachDirectLocalShellToTab(tab, linuxManager)
            }
        }

        return tab
    }

    private fun attachDirectLocalShellToTab(
        tab: SessionTab,
        linuxManager: com.example.data.linux.EmbeddedLinuxManager
    ) {
        runCatching {
            val proc = linuxManager.startDirectLocalShellProcess()
            tab.localProcess = proc
            tab.status = SshConnectionStatus.CONNECTED
            refreshTabs()

            val outStream = proc.outputStream
            tab.localStdinSink = { rawBytes ->
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        // Translate PTY CR (\r) to LF (\n) for pipe-backed local shell and echo locally
                        val normalized = ByteArray(rawBytes.size) { i ->
                            if (rawBytes[i] == '\r'.code.toByte()) '\n'.code.toByte() else rawBytes[i]
                        }
                        val echoBytes = ByteArrayOutputStream()
                        for (b in rawBytes) {
                            when (b) {
                                '\r'.code.toByte(), '\n'.code.toByte() -> {
                                    echoBytes.write('\r'.code)
                                    echoBytes.write('\n'.code)
                                }
                                0x7f.toByte(), 0x08.toByte() -> {
                                    echoBytes.write(byteArrayOf(0x08, ' '.code.toByte(), 0x08))
                                }
                                else -> echoBytes.write(b.toInt())
                            }
                        }
                        val echoed = echoBytes.toByteArray()
                        if (echoed.isNotEmpty()) {
                            tab.parser.processBytes(echoed, echoed.size)
                        }
                        outStream.write(normalized)
                        outStream.flush()
                    }.let {}
                }
            }

            // Initial banner & prompt
            val welcome = "\u001b[1;32m[Alpine Linux local shell connected]\u001b[0m\r\nalpine:/root# "
            val welcomeBytes = welcome.toByteArray(Charsets.UTF_8)
            tab.parser.processBytes(welcomeBytes, welcomeBytes.size)

            scope.launch(Dispatchers.IO) {
                val buf = ByteArray(4096)
                val ins = proc.inputStream
                try {
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        // Normalize bare \n to \r\n for terminal display
                        val normalized = ByteArrayOutputStream(n * 2)
                        for (i in 0 until n) {
                            val b = buf[i]
                            if (b == '\n'.code.toByte() && (i == 0 || buf[i - 1] != '\r'.code.toByte())) {
                                normalized.write('\r'.code)
                            }
                            normalized.write(b.toInt())
                        }
                        val chunk = normalized.toByteArray()
                        tab.parser.processBytes(chunk, chunk.size)
                        tab.appendTranscriptAsync(chunk, chunk.size)
                    }
                } catch (_: Exception) {
                } finally {
                    tab.status = SshConnectionStatus.DISCONNECTED
                    refreshTabs()
                }
            }
        }.onFailure { err ->
            val msg = "\u001b[31mLocal shell error: ${err.message}\u001b[0m\r\n"
            val bytes = msg.toByteArray(Charsets.UTF_8)
            tab.parser.processBytes(bytes, bytes.size)
            tab.status = SshConnectionStatus.ERROR
            refreshTabs()
        }.let {}
    }

    private fun launchSshConnectionForTab(
        tab: SessionTab,
        host: SshHost,
        privateKeyPem: String? = null,
        publicKeyOpenSsh: String? = null,
        isReconnect: Boolean = false
    ) {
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
                    // 1. Parse ANSI stream & mutate TerminalBuffer (updates buffer.versionFlow for Canvas)
                    tab.parser.processBytes(data, length)
                    // 2. Enqueue transcript logging asynchronously off the hot socket thread
                    tab.appendTranscriptAsync(data, length)
                    // 3. Only trigger top-level tab list recomposition if background tab unread badge changed
                    if (_activeTabId.value != tab.id && !tab.hasUnreadOutput) {
                        tab.hasUnreadOutput = true
                        refreshTabs()
                    }
                },
                onChannelExit = { exitStatus, exitSignal ->
                    val banner = SshExitBannerFormatter.applyChannelExitToTerminal(
                        buffer = tab.buffer,
                        parser = tab.parser,
                        exitStatus = exitStatus,
                        exitSignal = exitSignal
                    )
                    tab.appendTranscript(banner)
                },
                onStatusChanged = { newStatus, errorMsg ->
                    // If local 127.0.0.1:2222 Dropbear child drops JSch handshake under Android seccomp/SELinux,
                    // seamlessly attach the local Alpine Linux shell instead of looping on JSch errors.
                    if (isLocalEmbeddedLinuxHost(host) &&
                        newStatus == SshConnectionStatus.ERROR &&
                        tab.localProcess == null &&
                        !tab.userInitiatedClose
                    ) {
                        tab.reconnectJob?.cancel()
                        tab.reconnectController.cancelReconnect()
                        tab.sshClient = null
                        val ctx = appContext
                        if (ctx != null) {
                            scope.launch(Dispatchers.IO) {
                                val linuxManager = com.example.data.linux.EmbeddedLinuxManager.getInstance(ctx)
                                attachDirectLocalShellToTab(tab, linuxManager)
                            }
                            return@SshClientManager
                        }
                    }

                    tab.status = newStatus
                    if (newStatus == SshConnectionStatus.DISCONNECTED || newStatus == SshConnectionStatus.ERROR) {
                        // Capture working directory & OSC 88 state before clearing session state
                        reconnectionManager.captureTabRestoreContext(tab)
                        tab.buffer.oscState.onSessionDisconnected()
                        val exitCode = tab.sshClient?.lastExitStatus
                        if (reconnectionManager.shouldAutoReconnect(
                                tab = tab,
                                newStatus = newStatus,
                                exitCode = exitCode,
                                userInitiatedClose = tab.userInitiatedClose
                            )
                        ) {
                            reconnectionManager.onUnexpectedSessionDisconnect(
                                tab = tab,
                                reason = errorMsg
                            ) { targetTab, delayMs ->
                                scheduleTabReconnectLoop(targetTab, overrideDelayMs = delayMs)
                            }
                        }
                    }
                    if (newStatus == SshConnectionStatus.CONNECTED) {
                        val wasReconnecting = isReconnect || tab.reconnectController.snapshot.attempt > 0
                        reconnectionManager.onSessionRestored(tab)
                        tab.sshClient?.lastHandshakeInfo?.let { info ->
                            val bannerLine = "\u001b[1;32m[SSH Handshake] Connected via ${info.authMethod} (${info.serverVersion}, ${info.handshakeLatencyMs}ms)\u001b[0m\r\n"
                            tab.parser.processString(bannerLine)
                            tab.appendTranscript(
                                "[SSH Handshake] Connected via ${info.authMethod} (${info.serverVersion})"
                            )
                        }
                        if (wasReconnecting) {
                            tab.parser.processString(
                                "\u001b[1;36m[Reconnection Manager] SSH session automatically restored.\u001b[0m\r\n"
                            )
                            val autoResumeCmd = reconnectionManager.resolvePostReconnectCommand(tab)
                            if (autoResumeCmd != null) {
                                tab.sshClient?.sendText(autoResumeCmd)
                                tab.buffer.oscState.dismissResume88Banner()
                            }
                        }
                    }
                    if (newStatus == SshConnectionStatus.ERROR && errorMsg != null) {
                        tab.parser.processString("\r\n\u001b[1;31m[Error: $errorMsg]\u001b[0m\r\n")
                        tab.appendTranscript("[Error: $errorMsg]")
                        if (!com.example.ui.terminal.TerminalNotificationManager.isAppInForeground.value) {
                            com.example.ui.terminal.OscNotificationMonitorService.emitSessionOscEvent(
                                appContext,
                                com.example.ui.terminal.TerminalOscNotification(
                                    oscCode = 9,
                                    title = "SSH Session Error",
                                    message = errorMsg,
                                    sessionTitle = tab.title,
                                    tabId = tab.id,
                                    isErrorState = true
                                )
                            )
                        }
                    }
                    refreshTabs()
                    syncKeepAliveService()
                }
            )
            tab.sshClient = client
            tab.portForwards.value.forEach { existingRule ->
                client.addPortForward(existingRule)
            }
            tab.requestedPtyDimensions?.let { dims ->
                client.resizePty(dims.cols, dims.rows, dims.widthPx, dims.heightPx)
            }

            tab.parser.processString(
                "\u001b[1;36m[SSH] ${if (isReconnect) "Reconnecting" else "Initiating connection"} to ${host.username}@${host.host}:${host.port}...\u001b[0m\r\n"
            )

            val initDims = tab.requestedPtyDimensions
            client.connect(
                initialCols = initDims?.cols ?: tab.buffer.cols,
                initialRows = initDims?.rows ?: tab.buffer.rows,
                initialWidthPx = initDims?.widthPx ?: (tab.buffer.cols * 8),
                initialHeightPx = initDims?.heightPx ?: (tab.buffer.rows * 16)
            )
        }
    }

    private fun scheduleTabReconnectLoop(tab: SessionTab, overrideDelayMs: Long? = null) {
        val host = tab.host ?: return
        tab.reconnectJob?.cancel()
        tab.reconnectJob = scope.launch(Dispatchers.IO) {
            val delayMs = overrideDelayMs ?: tab.reconnectController.snapshot.nextRetryDelayMs
            if (delayMs < 1000L) {
                tab.reconnectController.updateCountdownSeconds(1)
                refreshTabs()
                kotlinx.coroutines.delay(delayMs.coerceAtLeast(150L))
                if (tab.reconnectController.snapshot.phase != ReconnectPhase.SCHEDULED_RETRY) {
                    return@launch
                }
            } else {
                val totalSecs = ((delayMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                for (remaining in totalSecs downTo 1) {
                    tab.reconnectController.updateCountdownSeconds(remaining)
                    refreshTabs()
                    kotlinx.coroutines.delay(1000L)
                    if (tab.reconnectController.snapshot.phase != ReconnectPhase.SCHEDULED_RETRY) {
                        return@launch
                    }
                }
            }
            tab.reconnectController.markReconnecting()
            refreshTabs()
            launchSshConnectionForTab(tab, host, isReconnect = true)
        }
    }

    fun triggerImmediateReconnect(tabId: String = _activeTabId.value) {
        val tab = _tabs.value.find { it.id == tabId } ?: getActiveTab() ?: return
        val host = tab.host ?: return
        tab.userInitiatedClose = false
        tab.reconnectJob?.cancel()
        tab.reconnectController.markReconnecting()
        refreshTabs()
        launchSshConnectionForTab(tab, host, isReconnect = true)
    }

    fun cancelTabReconnect(tabId: String = _activeTabId.value) {
        val tab = _tabs.value.find { it.id == tabId } ?: getActiveTab() ?: return
        tab.reconnectJob?.cancel()
        tab.reconnectController.cancelReconnect()
        refreshTabs()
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
    ): SshCommandResult = SshService.executeRemoteCommand(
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
    ): KeyDeploymentResult = SshService.deployPublicKeyToVps(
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

    /**
     * Emits text into the active tab's Flow-based SSH stdin stream, debouncing rapid keystrokes
     * and translating any soft-keyboard linefeeds (\n) to PTY Carriage Returns (\r).
     */
    fun sendTextToActiveTab(text: String, ctrl: Boolean = false, alt: Boolean = false) {
        if (text.isEmpty()) return
        val tab = getActiveTab() ?: return
        if (tab.buffer.oscState.snapshot.value.waitKey9.active &&
            (text.contains('\r') || text.contains('\n') || text.contains(' ') || text.contains('\u001b'))
        ) {
            tab.buffer.oscState.clearWaitKey9()
        }
        tab.buffer.recordUserInput()
        tab.stdinFlow.emitText(text = text, ctrl = ctrl, alt = alt)
    }

    fun sendKeyToActiveTab(
        unicodeKey: Int,
        shift: Boolean = false,
        alt: Boolean = false,
        ctrl: Boolean = false
    ) {
        val tab = getActiveTab() ?: return
        if (tab.buffer.oscState.snapshot.value.waitKey9.active &&
            (unicodeKey == KittyProtocol.KEY_ENTER || unicodeKey == KittyProtocol.KEY_ESCAPE || unicodeKey == ' '.code)
        ) {
            tab.buffer.oscState.clearWaitKey9()
        }
        tab.buffer.recordUserInput()
        tab.stdinFlow.emitKey(
            unicodeKey = unicodeKey,
            shift = shift,
            alt = alt,
            ctrl = ctrl
        )
    }

    fun sendBytesToActiveTab(bytes: ByteArray, normalizeNewlinesToCr: Boolean = false) {
        if (bytes.isEmpty()) return
        val tab = getActiveTab() ?: return
        tab.buffer.recordUserInput()
        tab.stdinFlow.emitBytes(bytes = bytes, normalizeNewlinesToCr = normalizeNewlinesToCr)
    }

    /**
     * Translates touch scrolling on the Alternate Screen (`journalctl`, `batcat`, `less`, `tmux`, `vim`)
     * into SGR mouse wheel sequences (when mouse tracking is active) or cursor Up/Down line keys.
     *
     * @param linesDelta positive when scrolling up into earlier lines, negative when scrolling down.
     */
    fun sendAlternateScreenScrollToActiveTab(linesDelta: Int, col: Int = 1, row: Int = 1) {
        if (linesDelta == 0) return
        val tab = getActiveTab() ?: return
        if (!tab.buffer.isAlternateBuffer) return
        tab.buffer.recordUserInput()

        val steps = kotlin.math.abs(linesDelta).coerceIn(1, 6)
        val isScrollUp = linesDelta > 0
        val safeCol = col.coerceIn(1, tab.buffer.cols.coerceAtLeast(1))
        val safeRow = row.coerceIn(1, tab.buffer.rows.coerceAtLeast(1))

        val payload = buildString {
            if (tab.buffer.mouseTrackingMode != 0) {
                val buttonCode = if (isScrollUp) 64 else 65
                repeat(steps) {
                    if (tab.buffer.sgrMouseMode) {
                        append("\u001b[<$buttonCode;$safeCol;${safeRow}M")
                    } else {
                        val cb = (buttonCode + 32).toChar()
                        val cx = (safeCol.coerceIn(1, 223) + 32).toChar()
                        val cy = (safeRow.coerceIn(1, 223) + 32).toChar()
                        append("\u001b[M$cb$cx$cy")
                    }
                }
            } else {
                val arrowSeq = if (isScrollUp) {
                    if (tab.buffer.applicationCursorKeysMode) "\u001bOA" else "\u001b[A"
                } else {
                    if (tab.buffer.applicationCursorKeysMode) "\u001bOB" else "\u001b[B"
                }
                repeat(steps) {
                    append(arrowSeq)
                }
            }
        }
        if (payload.isNotEmpty()) {
            tab.stdinFlow.emitBytes(payload.toByteArray(Charsets.UTF_8), normalizeNewlinesToCr = false)
        }
    }

    fun closeTab(tabId: String) {
        val tab = _tabs.value.find { it.id == tabId } ?: return
        tab.userInitiatedClose = true
        tab.buffer.oscState.onSessionDisconnected()
        tab.sshClient?.disconnect()
        tab.closeResources()

        val updated = _tabs.value.filter { it.id != tabId }
        _tabs.value = updated

        if (_activeTabId.value == tabId) {
            _activeTabId.value = updated.lastOrNull()?.id ?: ""
        }
        syncKeepAliveService()
    }

    fun setTabTheme(tabId: String, theme: RainglowTheme) {
        val targetTab = _tabs.value.find { it.id == tabId } ?: getActiveTab() ?: return
        val hostId = targetTab.host?.id

        // Apply to target tab and any split/duplicate tab sharing the same host profile
        val matchingTabs = _tabs.value.filter {
            it.id == targetTab.id || (hostId != null && it.host?.id == hostId)
        }
        for (t in matchingTabs) {
            val oldTheme = t.theme
            t.theme = theme
            if (t.isParserInitialized()) {
                t.parser.updateTheme(theme)
            }
            t.buffer.applyThemeChange(oldTheme, theme)
        }

        // Persist defaultThemeId to saved session in Room if applicable
        if (hostId != null && database != null) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val existing = database.savedSessionDao().getSessionById(hostId)
                    if (existing != null && existing.defaultThemeId != theme.id) {
                        database.savedSessionDao().updateSession(existing.copy(defaultThemeId = theme.id))
                    }
                }.let {}
            }
        }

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

    fun approveOsc52ClipboardRead(tabId: String = _activeTabId.value) {
        val tab = _tabs.value.find { it.id == tabId } ?: getActiveTab() ?: return
        val req = tab.buffer.oscState.consumeOsc52ClipboardRead() ?: return
        val clipText = com.example.ui.terminal.TerminalNotificationManager.readSystemClipboard(appContext)
        val encoded = com.example.kitty.TerminalOscState.encodeBase64(clipText)
        val response = "\u001b]52;${req.selectionTarget};$encoded\u001b\\"
        val bytes = response.toByteArray(Charsets.UTF_8)
        if (tab.sshClient != null) {
            tab.sshClient?.sendBytes(bytes)
        } else {
            tab.stdinFlow.emitBytes(bytes, normalizeNewlinesToCr = false)
        }
    }

    fun denyOsc52ClipboardRead(tabId: String = _activeTabId.value) {
        val tab = _tabs.value.find { it.id == tabId } ?: getActiveTab() ?: return
        tab.buffer.oscState.consumeOsc52ClipboardRead()
    }

    fun executeOsc88Resume(tabId: String = _activeTabId.value) {
        val tab = _tabs.value.find { it.id == tabId } ?: getActiveTab() ?: return
        val spec = tab.buffer.oscState.snapshot.value.resumeSpec88 ?: return
        if (spec.isExpired()) {
            tab.buffer.oscState.clearResume88(spec.id)
            return
        }
        val fullCmd = if (!spec.cwd.isNullOrBlank()) {
            val escapedCwd = spec.cwd.replace("'", "'\\''")
            "cd '$escapedCwd' && ${spec.command}\r"
        } else {
            "${spec.command}\r"
        }
        tab.buffer.recordUserInput()
        tab.stdinFlow.emitText(fullCmd)
        tab.buffer.oscState.dismissResume88Banner()
    }

    fun dismissOsc88ResumePrompt(tabId: String = _activeTabId.value) {
        val tab = _tabs.value.find { it.id == tabId } ?: getActiveTab() ?: return
        tab.buffer.oscState.dismissResume88Banner()
    }

    fun clearOsc88Resume(tabId: String = _activeTabId.value) {
        val tab = _tabs.value.find { it.id == tabId } ?: getActiveTab() ?: return
        tab.buffer.oscState.clearResume88()
    }

    fun addPortForward(tabId: String = _activeTabId.value, rule: PortForwardRule): Result<PortForwardRule> {
        val tab = _tabs.value.find { it.id == tabId } ?: getActiveTab()
            ?: return Result.failure(IllegalStateException("No active session tab"))
        val client = tab.sshClient
        return if (client != null) {
            client.addPortForward(rule).onSuccess { added ->
                tab.updatePortForwards(client.getPortForwards())
                val msg = "\u001b[1;36m[SSH Port Forward] Active ${added.toCliSpec()}\u001b[0m\r\n"
                tab.parser.processString(msg)
                tab.appendTranscript("[SSH Port Forward] Active ${added.toCliSpec()}")
                refreshTabs()
            }
        } else {
            val validated = PortForwardValidator.validateRule(
                direction = rule.direction,
                bindHost = rule.bindHost,
                bindPort = rule.bindPort,
                targetHost = rule.targetHost,
                targetPort = rule.targetPort
            ).getOrElse { return Result.failure(it) }
            val assigned = if (validated.bindPort == 0) 30000 else validated.bindPort
            val finalRule = validated.copy(
                id = rule.id,
                label = rule.label.ifBlank {
                    "${validated.direction.flag} :$assigned → ${validated.targetHost}:${validated.targetPort}"
                },
                active = true,
                assignedPort = assigned
            )
            val updated = tab.portForwards.value
                .filterNot {
                    it.id == finalRule.id || (it.direction == finalRule.direction && it.bindHost == finalRule.bindHost && it.assignedPort == finalRule.assignedPort)
                } + finalRule
            tab.updatePortForwards(updated)
            val msg = "\u001b[1;36m[SSH Port Forward] Active ${finalRule.toCliSpec()}\u001b[0m\r\n"
            tab.parser.processString(msg)
            tab.appendTranscript("[SSH Port Forward] Active ${finalRule.toCliSpec()}")
            refreshTabs()
            Result.success(finalRule)
        }
    }

    fun removePortForward(tabId: String = _activeTabId.value, ruleId: String): Boolean {
        val tab = _tabs.value.find { it.id == tabId } ?: getActiveTab() ?: return false
        val client = tab.sshClient
        if (client != null) {
            val removed = client.removePortForward(ruleId)
            tab.updatePortForwards(client.getPortForwards())
            refreshTabs()
            return removed
        } else {
            val before = tab.portForwards.value
            val after = before.filterNot { it.id == ruleId }
            tab.updatePortForwards(after)
            refreshTabs()
            return after.size != before.size
        }
    }

    private fun syncKeepAliveService() {
        val ctx = appContext ?: return
        val activeSessions = _tabs.value.filter {
            it.host != null && it.status == SshConnectionStatus.CONNECTED
        }
        SshKeepAliveService.updateKeepAliveState(ctx, activeSessions)
        if (_tabs.value.isNotEmpty()) {
            com.example.ui.terminal.OscNotificationMonitorService.startServiceIfNeeded(ctx)
        } else {
            com.example.ui.terminal.OscNotificationMonitorService.stopServiceIfIdle(ctx)
        }
    }

    private fun refreshTabs() {
        _tabs.value = _tabs.value.toList()
    }
}

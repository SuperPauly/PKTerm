package com.example.data.ssh

import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.core.contracts.TabId
import com.example.core.contracts.TerminalSize
import com.example.core.contracts.VaultError
import com.example.core.contracts.getOrElse
import com.example.core.runtime.MachineSessionHub
import com.example.core.terminal.MouseEncoder
import com.example.data.db.AppDatabase
import com.example.data.linux.LocalAlpineTransport
import com.example.data.model.SshHost
import com.example.data.security.HostKeyPromptDetails
import com.example.data.security.HostKeyVerifier
import com.example.data.security.KeystoreManager
import com.example.data.security.PresentedHostKey
import com.example.kitty.AnsiParser
import com.example.kitty.KittyProtocol
import com.example.kitty.TerminalBuffer
import com.example.theme.RainglowTheme
import com.example.theme.RainglowThemes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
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
    var localShellAttached = false

    @Volatile
    var stdinSink: (suspend (ByteArray) -> Unit)? = null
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
            val sink = stdinSink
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
        stdinSink = null
        localShellAttached = false
        stdinFlow.close()
        buffer.close()
        transcriptChannel.close()
        transcriptScope.cancel()
    }
}

class SessionManager(
    private val scope: CoroutineScope,
    private val database: AppDatabase? = null,
    private val appContext: android.content.Context? = null,
    private val machineSessions: MachineSessionHub = MachineSessionHub(scope),
    private val notifications: com.example.ui.terminal.TerminalNotificationManager =
        com.example.ui.terminal.TerminalNotificationManager(),
    private val oscEvents: com.example.ui.terminal.OscEventBus = com.example.ui.terminal.OscEventBus(notifications),
    private val keepAlive: SshKeepAliveController = SshKeepAliveController(),
) {
    @Volatile
    private var embeddedLinuxManager: com.example.data.linux.EmbeddedLinuxManager? = null

    private fun embeddedLinux(ctx: android.content.Context): com.example.data.linux.EmbeddedLinuxManager =
        embeddedLinuxManager ?: synchronized(this) {
            embeddedLinuxManager ?: com.example.data.linux.EmbeddedLinuxManager(
                ctx.applicationContext,
            ).also { embeddedLinuxManager = it }
        }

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
        val current = _pendingHostKeyPrompt.value
        _pendingHostKeyPrompt.value = null
        current?.onReject()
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
        return try {
            deferred.await()
        } finally {
            if (_pendingHostKeyPrompt.value === wrappedPrompt) {
                _pendingHostKeyPrompt.value = null
            }
        }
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
            val rawKeyBytes = HostKeyVerifier.deriveHostKeyBytes(
                host = host.host,
                port = host.port,
                rotationSalt = if (simulateKeyChanged) "rotated-${System.currentTimeMillis()}" else ""
            )
            val rawKeyBase64 = Base64.encodeToString(rawKeyBytes, Base64.NO_WRAP)
            val accepted = HostKeyVerifier.verifyHostKey(
                presented = PresentedHostKey(
                    host = host.host,
                    port = host.port,
                    keyType = "ssh-ed25519",
                    publicKeyBase64 = rawKeyBase64,
                    serverLabel = host.label,
                    keyChangedHint = simulateKeyChanged
                ),
                knownHostDao = database?.knownHostDao(),
                alwaysPrompt = true,
                requestPrompt = ::requestHostKeyVerification
            )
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
            isAppInForeground = { notifications.isAppInForeground.value },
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
                oscEvents.emit(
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
            isAppInForeground = { notifications.isAppInForeground.value },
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
                oscEvents.emit(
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
            isAppInForeground = { notifications.isAppInForeground.value },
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
                oscEvents.emit(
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
            val linuxManager = embeddedLinux(ctx)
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

    private suspend fun attachDirectLocalShellToTab(
        tab: SessionTab,
        linuxManager: com.example.data.linux.EmbeddedLinuxManager
    ) {
        if (tab.userInitiatedClose) return
        runCatching {
            val tabId = TabId(tab.id)
            val transport = LocalAlpineTransport(linuxManager::startDirectLocalShellProcess, linuxManager::startCommand)
            val shell = machineSessions.open(tabId, transport)
                .getOrElse { error(it.message) }
            if (tab.userInitiatedClose) {
                machineSessions.close(tabId, shell)
                return
            }
            tab.localShellAttached = true
            tab.status = SshConnectionStatus.CONNECTED
            refreshTabs()

            tab.stdinSink = { rawBytes ->
                // Translate PTY CR to LF for the pipe and echo locally.
                val normalized = ByteArray(rawBytes.size) { i ->
                    if (rawBytes[i] == '\r'.code.toByte()) '\n'.code.toByte() else rawBytes[i]
                }
                val echoed = localShellEcho(rawBytes)
                if (echoed.isNotEmpty()) tab.parser.processBytes(echoed, echoed.size)
                machineSessions.write(tabId, normalized)
            }

            val welcome = "\u001b[1;32m[Alpine Linux Bash runtime verified]\u001b[0m\r\n"
            val welcomeBytes = welcome.toByteArray(Charsets.UTF_8)
            tab.parser.processBytes(welcomeBytes, welcomeBytes.size)

            scope.launch(Dispatchers.IO) {
                try {
                    shell.output.collect { buf ->
                        val n = buf.size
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
                } catch (_: java.io.IOException) {
                } finally {
                    machineSessions.close(tabId, shell)
                    tab.status = SshConnectionStatus.DISCONNECTED
                    refreshTabs()
                }
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            val msg = "\u001b[31mLocal shell error: ${err.message}\u001b[0m\r\n"
            val bytes = msg.toByteArray(Charsets.UTF_8)
            tab.parser.processBytes(bytes, bytes.size)
            tab.status = SshConnectionStatus.ERROR
            refreshTabs()
        }.let {}
    }

    private fun localShellEcho(bytes: ByteArray): ByteArray {
        val echo = ByteArrayOutputStream()
        for (byte in bytes) {
            when (byte) {
                '\r'.code.toByte(), '\n'.code.toByte() -> {
                    echo.write('\r'.code)
                    echo.write('\n'.code)
                }
                0x7f.toByte(), 0x08.toByte() -> echo.write(byteArrayOf(0x08, ' '.code.toByte(), 0x08))
                else -> echo.write(byte.toInt())
            }
        }
        return echo.toByteArray()
    }

    private fun failVaultConnection(tab: SessionTab, error: VaultError) {
        tab.status = SshConnectionStatus.ERROR
        tab.parser.processString("\u001b[31mSSH credential error: ${error.description}\u001b[0m\r\n")
        refreshTabs()
    }

    private fun launchSshConnectionForTab(
        tab: SessionTab,
        host: SshHost,
        privateKeyPem: String? = null,
        publicKeyOpenSsh: String? = null,
        isReconnect: Boolean = false
    ) {
        scope.launch(Dispatchers.IO) {
            if (tab.userInitiatedClose) return@launch
            if (isReconnect) machineSessions.close(TabId(tab.id))
            val keyEntity = host.keyId?.let { database?.sshKeyDao()?.getKeyById(it) }
            val resolvedPrivKey = privateKeyPem ?: keyEntity?.let { key ->
                val ciphertext = key.encryptedPrivateKey.ifEmpty {
                    return@launch failVaultConnection(tab, VaultError.InvalidCiphertext)
                }
                KeystoreManager.decrypt(ciphertext)
                    .getOrElse { return@launch failVaultConnection(tab, it) }
            }
            val resolvedPubKey = publicKeyOpenSsh ?: keyEntity?.publicKey

            val sshOutput = Channel<ByteArray>(Channel.RENDEZVOUS)
            val client = SshClientManager(
                hostConfig = host,
                privateKeyPem = resolvedPrivKey,
                publicKeyOpenSsh = resolvedPubKey,
                database = database,
                onHostKeyVerificationPrompt = { promptDetails ->
                    requestHostKeyVerification(promptDetails)
                },
                onDataReceived = { data, length ->
                    sshOutput.send(data.copyOf(length))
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
                    if (newStatus == SshConnectionStatus.DISCONNECTED || newStatus == SshConnectionStatus.ERROR) sshOutput.close()
                    // If local 127.0.0.1:2222 Dropbear child drops JSch handshake under Android seccomp/SELinux,
                    // seamlessly attach the local Alpine Linux shell instead of looping on JSch errors.
                    val needsLocalShell = isLocalEmbeddedLinuxHost(host) && !tab.localShellAttached && !tab.userInitiatedClose
                    if (newStatus == SshConnectionStatus.ERROR && needsLocalShell) {
                        tab.reconnectJob?.cancel()
                        tab.reconnectController.cancelReconnect()
                        tab.sshClient = null
                        val ctx = appContext
                        if (ctx != null) {
                            scope.launch(Dispatchers.IO) {
                                machineSessions.close(TabId(tab.id))
                                val linuxManager = embeddedLinux(ctx)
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
                        if (!notifications.isAppInForeground.value) {
                            oscEvents.emit(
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
            val tabId = TabId(tab.id)
            val shell = machineSessions.open(
                tabId,
                SshMachineTransport(scope, client, sshOutput.receiveAsFlow()),
                TerminalSize(
                    columns = initDims?.cols ?: tab.buffer.cols,
                    rows = initDims?.rows ?: tab.buffer.rows,
                    widthPx = initDims?.widthPx ?: (tab.buffer.cols * 8),
                    heightPx = initDims?.heightPx ?: (tab.buffer.rows * 16)
                )
            ).getOrNull() ?: return@launch
            if (tab.userInitiatedClose) {
                machineSessions.close(tabId, shell)
                return@launch
            }
            tab.stdinSink = { bytes -> machineSessions.write(tabId, bytes) }
            try {
                shell.output.collect { bytes ->
                    if (!tab.userInitiatedClose) handleSshOutput(tab, bytes)
                }
            } finally {
                machineSessions.close(tabId, shell)
            }
        }
    }

    private fun handleSshOutput(tab: SessionTab, bytes: ByteArray) {
        tab.parser.processBytes(bytes, bytes.size)
        tab.appendTranscriptAsync(bytes, bytes.size)
        if (_activeTabId.value != tab.id && !tab.hasUnreadOutput) {
            tab.hasUnreadOutput = true
            refreshTabs()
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
                val buttonCode = if (isScrollUp) MouseEncoder.WHEEL_UP else MouseEncoder.WHEEL_DOWN
                repeat(steps) {
                    append(MouseEncoder.encode(buttonCode, safeCol, safeRow, sgr = tab.buffer.sgrMouseMode))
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
        scope.launch { machineSessions.close(TabId(tabId)) }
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
        val clipText = notifications.readSystemClipboard(appContext)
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
        keepAlive.updateKeepAliveState(ctx, activeSessions)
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

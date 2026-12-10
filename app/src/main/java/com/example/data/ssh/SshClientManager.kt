package com.example.data.ssh

import com.example.data.db.AppDatabase
import com.example.data.model.SshHost
import com.example.data.security.HostKeyPromptDetails
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

enum class SshConnectionStatus {
    IDLE,
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
    ERROR
}

data class PtyDimensions(
    val cols: Int,
    val rows: Int,
    val widthPx: Int,
    val heightPx: Int
)

class SshClientManager(
    val hostConfig: SshHost,
    val privateKeyPem: String? = null,
    val publicKeyOpenSsh: String? = null,
    val database: AppDatabase? = null,
    val onHostKeyVerificationPrompt: (suspend (HostKeyPromptDetails) -> Boolean)? = null,
    val onDataReceived: suspend (ByteArray, Int) -> Unit,
    val onStatusChanged: (SshConnectionStatus, String?) -> Unit,
    val onChannelExit: ((exitStatus: Int?, exitSignal: String?) -> Unit)? = null
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var session: Session? = null
    private var shellChannel: ChannelShell? = null
    private var outputStream: OutputStream? = null
    private var inputStream: InputStream? = null
    private var readJob: Job? = null
    private var writeJob: Job? = null

    // Unbounded FIFO channel + flow for stdin and protocol replies (never drops keystrokes or responses)
    private val stdinChannel = kotlinx.coroutines.channels.Channel<ByteArray>(
        kotlinx.coroutines.channels.Channel.UNLIMITED
    )
    private val _stdinBytesFlow = MutableSharedFlow<ByteArray>(
        replay = 0,
        extraBufferCapacity = Int.MAX_VALUE,
        onBufferOverflow = BufferOverflow.SUSPEND
    )
    val stdinBytesFlow: SharedFlow<ByteArray> = _stdinBytesFlow.asSharedFlow()

    private val _status = MutableStateFlow(SshConnectionStatus.IDLE)
    val status = _status.asStateFlow()

    var lastHandshakeInfo: SshHandshakeInfo? = null
        private set

    @Volatile
    var lastExitStatus: Int? = null
        private set

    @Volatile
    var bytesSent: Long = 0L
        private set

    @Volatile
    var bytesReceived: Long = 0L
        private set

    private val ptySizeLock = Any()

    @Volatile
    var lastPtyCols: Int = -1
        private set

    @Volatile
    var lastPtyRows: Int = -1
        private set

    @Volatile
    var lastPtyWidthPx: Int = -1
        private set

    @Volatile
    var lastPtyHeightPx: Int = -1
        private set

    private var pendingPtyResizeBeforeConnect: Boolean = false
    private var isShellChannelOpen: Boolean = false

    val effectiveTerminalType: String
        get() = SshService.resolveTerminalType(hostConfig.terminalType)

    internal var sessionConnectorOverride: (suspend () -> Pair<Session, SshHandshakeInfo>)? = null
    internal var shellChannelOpenerOverride: (suspend (Session, String, Int, Int, Int, Int) -> ChannelShell?)? = null
    internal var onPtySizeApplied: ((PtyDimensions) -> Unit)? = null

    private val portForwardsLock = Any()
    private val activePortForwards = mutableListOf<PortForwardRule>()

    fun getSession(): Session? = session

    fun getPortForwards(): List<PortForwardRule> = synchronized(portForwardsLock) {
        activePortForwards.toList()
    }

    fun addPortForward(rule: PortForwardRule): Result<PortForwardRule> {
        val validated = PortForwardValidator.validateRule(
            direction = rule.direction,
            bindHost = rule.bindHost,
            bindPort = rule.bindPort,
            targetHost = rule.targetHost,
            targetPort = rule.targetPort
        ).getOrElse { return Result.failure(it) }

        return try {
            val activeSession = session
            val assigned = if (activeSession != null && activeSession.isConnected) {
                applyPortForwardToSession(activeSession, validated)
            } else {
                if (validated.bindPort == 0) 30000 else validated.bindPort
            }
            val finalRule = validated.copy(
                id = rule.id,
                label = rule.label.ifBlank {
                    "${validated.direction.flag} :$assigned → ${validated.targetHost}:${validated.targetPort}"
                },
                active = true,
                assignedPort = assigned
            )
            synchronized(portForwardsLock) {
                activePortForwards.removeAll {
                    it.id == finalRule.id || (it.direction == finalRule.direction && it.bindHost == finalRule.bindHost && it.assignedPort == finalRule.assignedPort)
                }
                activePortForwards.add(finalRule)
                Unit
            }
            Result.success(finalRule)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun removePortForward(ruleId: String): Boolean {
        val removed = synchronized(portForwardsLock) {
            val idx = activePortForwards.indexOfFirst { it.id == ruleId }
            if (idx >= 0) activePortForwards.removeAt(idx) else null
        } ?: return false

        try {
            val activeSession = session
            if (activeSession != null && activeSession.isConnected) {
                when (removed.direction) {
                    PortForwardDirection.LOCAL -> activeSession.delPortForwardingL(
                        removed.bindHost,
                        removed.assignedPort
                    )
                    PortForwardDirection.REMOTE -> activeSession.delPortForwardingR(
                        removed.bindHost,
                        removed.assignedPort
                    )
                }
            }
        } catch (_: Exception) {
        }
        return true
    }

    private fun applyPortForwardToSession(targetSession: Session, rule: PortForwardRule): Int = when (rule.direction) {
        PortForwardDirection.LOCAL -> {
            targetSession.setPortForwardingL(rule.bindHost, rule.bindPort, rule.targetHost, rule.targetPort)
        }
        PortForwardDirection.REMOTE -> {
            targetSession.setPortForwardingR(rule.bindHost, rule.bindPort, rule.targetHost, rule.targetPort)
            rule.bindPort
        }
    }

    private fun reapplyActivePortForwards(targetSession: Session) {
        val snapshot = synchronized(portForwardsLock) { activePortForwards.toList() }
        for (rule in snapshot) {
            if (!rule.active) continue
            runCatching {
                val assigned = applyPortForwardToSession(targetSession, rule)
                synchronized(portForwardsLock) {
                    val idx = activePortForwards.indexOfFirst { it.id == rule.id }
                    if (idx >= 0) {
                        activePortForwards[idx] = activePortForwards[idx].copy(assignedPort = assigned)
                    }
                }
            }.let {}
        }
    }

    suspend fun connect(
        initialCols: Int = 80,
        initialRows: Int = 24,
        initialWidthPx: Int = initialCols * 8,
        initialHeightPx: Int = initialRows * 16
    ) = withContext(Dispatchers.IO) {
        if (_status.value == SshConnectionStatus.CONNECTING || _status.value == SshConnectionStatus.CONNECTED) {
            return@withContext
        }

        try {
            lastExitStatus = null
            updateStatus(SshConnectionStatus.CONNECTING, "Connecting to ${hostConfig.host}:${hostConfig.port}...")

            val (connectedSession, handshakeInfo) = sessionConnectorOverride?.invoke()
                ?: SshService.createAndConnectSession(
                    hostConfig = hostConfig,
                    privateKeyPem = privateKeyPem,
                    publicKeyOpenSsh = publicKeyOpenSsh,
                    database = database,
                    onHostKeyVerificationPrompt = onHostKeyVerificationPrompt
                )

            session = connectedSession
            lastHandshakeInfo = handshakeInfo
            reapplyActivePortForwards(connectedSession)

            // Use any real PTY dimensions requested via resizePty() before the channel opened
            val openDims = synchronized(ptySizeLock) {
                if (lastPtyCols > 0 && lastPtyRows > 0) {
                    PtyDimensions(
                        cols = lastPtyCols,
                        rows = lastPtyRows,
                        widthPx = if (lastPtyWidthPx > 0) lastPtyWidthPx else lastPtyCols * 8,
                        heightPx = if (lastPtyHeightPx > 0) lastPtyHeightPx else lastPtyRows * 16
                    )
                } else {
                    val safeW = if (initialWidthPx > 0) initialWidthPx else initialCols * 8
                    val safeH = if (initialHeightPx > 0) initialHeightPx else initialRows * 16
                    PtyDimensions(initialCols, initialRows, safeW, safeH)
                }
            }

            val resolvedTerm = effectiveTerminalType

            // Open interactive shell channel via SshService (PTY merges stdout & stderr streams)
            val channel: ChannelShell? = if (shellChannelOpenerOverride != null) {
                shellChannelOpenerOverride!!.invoke(
                    connectedSession,
                    resolvedTerm,
                    openDims.cols,
                    openDims.rows,
                    openDims.widthPx,
                    openDims.heightPx
                )
            } else {
                SshService.openShellChannel(
                    session = connectedSession,
                    terminalType = resolvedTerm,
                    initialCols = openDims.cols,
                    initialRows = openDims.rows,
                    initialWidthPx = openDims.widthPx,
                    initialHeightPx = openDims.heightPx
                )
            }

            inputStream = channel?.inputStream
            outputStream = channel?.outputStream

            val postOpenResizeDims: PtyDimensions? = synchronized(ptySizeLock) {
                shellChannel = channel
                isShellChannelOpen = true
                if (lastPtyCols <= 0 || lastPtyRows <= 0) {
                    lastPtyCols = openDims.cols
                    lastPtyRows = openDims.rows
                    lastPtyWidthPx = openDims.widthPx
                    lastPtyHeightPx = openDims.heightPx
                    pendingPtyResizeBeforeConnect = false
                    null
                } else if (
                    pendingPtyResizeBeforeConnect ||
                    lastPtyCols != openDims.cols ||
                    lastPtyRows != openDims.rows ||
                    lastPtyWidthPx != openDims.widthPx ||
                    lastPtyHeightPx != openDims.heightPx
                ) {
                    pendingPtyResizeBeforeConnect = false
                    PtyDimensions(
                        cols = lastPtyCols,
                        rows = lastPtyRows,
                        widthPx = if (lastPtyWidthPx > 0) lastPtyWidthPx else lastPtyCols * 8,
                        heightPx = if (lastPtyHeightPx > 0) lastPtyHeightPx else lastPtyRows * 16
                    )
                } else {
                    pendingPtyResizeBeforeConnect = false
                    null
                }
            }

            // Re-send the real PTY size once the channel is open if resizePty() arrived before/during connect
            if (postOpenResizeDims != null) {
                applyPtySizeToChannel(channel, postOpenResizeDims)
            }

            updateStatus(SshConnectionStatus.CONNECTED, null)

            // Start sequential low-latency stdin writer and high-throughput stdout/stderr reader
            startWriting()
            startReading()

            // Run startup command if provided (terminated with CR \r for PTY execution)
            if (hostConfig.startupCommand.isNotEmpty()) {
                sendText(hostConfig.startupCommand.trimEnd('\r', '\n') + "\r")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            disconnect()
            throw e
        } catch (e: Exception) {
            android.util.Log.d("SshClientManager", "SSH connection ended: ${e.message}")
            updateStatus(SshConnectionStatus.ERROR, e.message ?: "Connection failed")
            disconnect()
        }
    }

    /**
     * Executes a remote command over an independent JSch `ChannelExec` channel on the active SSH session,
     * or establishes a temporary session if not yet connected.
     */
    suspend fun executeCommand(
        command: String,
        allocatePty: Boolean = false,
        timeoutMs: Long = 30_000L,
        onOutputLine: ((String) -> Unit)? = null
    ): SshCommandResult {
        val activeSession = session
        return if (activeSession != null && activeSession.isConnected) {
            SshService.executeCommandOnSession(
                session = activeSession,
                command = command,
                handshakeInfo = lastHandshakeInfo,
                allocatePty = allocatePty,
                timeoutMs = timeoutMs,
                onOutputLine = onOutputLine
            )
        } else {
            SshService.executeRemoteCommand(
                hostConfig = hostConfig,
                command = command,
                privateKeyPem = privateKeyPem,
                publicKeyOpenSsh = publicKeyOpenSsh,
                database = database,
                allocatePty = allocatePty,
                timeoutMs = timeoutMs,
                onHostKeyVerificationPrompt = onHostKeyVerificationPrompt,
                onOutputLine = onOutputLine
            )
        }
    }

    private fun startWriting() {
        writeJob?.cancel()
        writeJob = scope.launch {
            val out = outputStream ?: return@launch
            try {
                for (chunk in stdinChannel) {
                    if (!isActive || _status.value != SshConnectionStatus.CONNECTED) break
                    out.write(chunk)
                    out.flush()
                    bytesSent += chunk.size
                }
            } catch (e: Exception) {
                if (isActive && _status.value == SshConnectionStatus.CONNECTED) {
                    android.util.Log.d("SshClientManager", "Stdin write closed: ${e.message}")
                }
            }
        }
    }

    private fun startReading() {
        readJob?.cancel()
        readJob = scope.launch {
            val buffer = ByteArray(32768)
            var reachedEof = false
            try {
                val stream = inputStream ?: return@launch
                while (isActive && _status.value == SshConnectionStatus.CONNECTED) {
                    val count = stream.read(buffer, 0, buffer.size)
                    if (count == -1) {
                        reachedEof = true
                        break
                    }
                    if (count > 0) {
                        var totalCount = count
                        // Coalesce immediately available buffered bytes into the same 32 KB frame
                        while (totalCount < buffer.size) {
                            val avail = stream.available()
                            if (avail <= 0) break
                            val toRead = minOf(avail, buffer.size - totalCount)
                            val extra = stream.read(buffer, totalCount, toRead)
                            if (extra <= 0) break
                            totalCount += extra
                        }
                        bytesReceived += totalCount
                        onDataReceived(buffer, totalCount)
                    }
                }
            } catch (e: Exception) {
                if (isActive) {
                    updateStatus(SshConnectionStatus.ERROR, e.message ?: "Stream closed")
                }
            } finally {
                if (reachedEof) {
                    val ch = shellChannel
                    var waitIter = 0
                    while (ch != null && !ch.isClosed && waitIter < 5) {
                        kotlinx.coroutines.delay(10L)
                        waitIter++
                    }
                    val rawExitStatus = ch?.exitStatus ?: -1
                    val resolvedExitStatus = rawExitStatus.takeIf { it >= 0 }
                    lastExitStatus = resolvedExitStatus
                    onChannelExit?.invoke(resolvedExitStatus, null)
                }
                disconnect()
            }
        }
    }

    /**
     * Emits bytes into the unbounded FIFO SSH channel stdin pipeline without dropping under load.
     */
    fun sendBytes(data: ByteArray) {
        if (data.isEmpty()) return
        stdinChannel.trySend(data)
        _stdinBytesFlow.tryEmit(data)
    }

    suspend fun sendBytesSuspend(data: ByteArray) {
        if (data.isEmpty()) return
        stdinChannel.send(data)
        _stdinBytesFlow.emit(data)
    }

    fun sendText(text: String) {
        if (text.isEmpty()) return
        val normalized = if (text.contains('\n')) {
            text.replace("\r\n", "\r").replace('\n', '\r')
        } else {
            text
        }
        sendBytes(normalized.toByteArray(Charsets.UTF_8))
    }

    fun resizePty(cols: Int, rows: Int, widthPx: Int = cols * 8, heightPx: Int = rows * 16) {
        if (cols <= 0 || rows <= 0) return
        val safeWidthPx = if (widthPx > 0) widthPx else cols * 8
        val safeHeightPx = if (heightPx > 0) heightPx else rows * 16
        val toApply: Pair<ChannelShell?, PtyDimensions>? = synchronized(ptySizeLock) {
            val unchanged = cols == lastPtyCols &&
                rows == lastPtyRows &&
                safeWidthPx == lastPtyWidthPx &&
                safeHeightPx == lastPtyHeightPx
            lastPtyCols = cols
            lastPtyRows = rows
            lastPtyWidthPx = safeWidthPx
            lastPtyHeightPx = safeHeightPx
            val dims = PtyDimensions(cols, rows, safeWidthPx, safeHeightPx)
            val ch = shellChannel
            if (!isShellChannelOpen && ch == null) {
                pendingPtyResizeBeforeConnect = true
                null
            } else if (unchanged && !pendingPtyResizeBeforeConnect) {
                null
            } else {
                pendingPtyResizeBeforeConnect = false
                ch to dims
            }
        }
        if (toApply != null) {
            scope.launch {
                applyPtySizeToChannel(toApply.first, toApply.second)
            }
        }
    }

    private fun applyPtySizeToChannel(ch: ChannelShell?, dims: PtyDimensions) {
        try {
            onPtySizeApplied?.invoke(dims)
            if (ch != null && ch.isConnected) {
                ch.setPtySize(dims.cols, dims.rows, dims.widthPx, dims.heightPx)
            }
        } catch (e: Exception) {
            android.util.Log.d("SshClientManager", "PTY resize ignored: ${e.message}")
        }
    }

    internal fun attachOutputStreamForTest(out: OutputStream) {
        outputStream = out
        _status.value = SshConnectionStatus.CONNECTED
        startWriting()
    }

    fun disconnect() {
        try {
            readJob?.cancel()
            readJob = null
            writeJob?.cancel()
            writeJob = null
            synchronized(ptySizeLock) {
                isShellChannelOpen = false
                shellChannel?.disconnect()
                shellChannel = null
            }
            session?.disconnect()
            session = null
            inputStream?.close()
            outputStream?.close()
        } catch (e: Exception) {
            android.util.Log.d("SshClientManager", "Disconnect cleanup: ${e.message}")
        } finally {
            if (_status.value != SshConnectionStatus.ERROR) {
                updateStatus(SshConnectionStatus.DISCONNECTED, null)
            }
        }
    }

    private fun updateStatus(newStatus: SshConnectionStatus, message: String?) {
        _status.value = newStatus
        onStatusChanged(newStatus, message)
    }
}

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

class SshClientManager(
    val hostConfig: SshHost,
    val privateKeyPem: String? = null,
    val publicKeyOpenSsh: String? = null,
    val database: AppDatabase? = null,
    val onHostKeyVerificationPrompt: (suspend (HostKeyPromptDetails) -> Boolean)? = null,
    val onDataReceived: (ByteArray, Int) -> Unit,
    val onStatusChanged: (SshConnectionStatus, String?) -> Unit
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var session: Session? = null
    private var shellChannel: ChannelShell? = null
    private var outputStream: OutputStream? = null
    private var inputStream: InputStream? = null
    private var readJob: Job? = null
    private var writeJob: Job? = null

    // Flow-based stdin stream: coalesces rapid keystroke bursts and guarantees FIFO ordering
    private val _stdinBytesFlow = MutableSharedFlow<ByteArray>(
        replay = 0,
        extraBufferCapacity = 512,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val stdinBytesFlow: SharedFlow<ByteArray> = _stdinBytesFlow.asSharedFlow()

    private val _status = MutableStateFlow(SshConnectionStatus.IDLE)
    val status = _status.asStateFlow()

    var lastHandshakeInfo: SshHandshakeInfo? = null
        private set

    @Volatile
    var bytesSent: Long = 0L
        private set

    @Volatile
    var bytesReceived: Long = 0L
        private set

    private var lastPtyCols: Int = -1
    private var lastPtyRows: Int = -1

    fun getSession(): Session? = session

    suspend fun connect(initialCols: Int = 80, initialRows: Int = 24) = withContext(Dispatchers.IO) {
        if (_status.value == SshConnectionStatus.CONNECTING || _status.value == SshConnectionStatus.CONNECTED) {
            return@withContext
        }

        try {
            updateStatus(SshConnectionStatus.CONNECTING, "Connecting to ${hostConfig.host}:${hostConfig.port}...")

            val (connectedSession, handshakeInfo) = SshService.createAndConnectSession(
                hostConfig = hostConfig,
                privateKeyPem = privateKeyPem,
                publicKeyOpenSsh = publicKeyOpenSsh,
                database = database,
                scope = scope,
                onHostKeyVerificationPrompt = onHostKeyVerificationPrompt
            )

            session = connectedSession
            lastHandshakeInfo = handshakeInfo

            // Open interactive shell channel via SshService (PTY merges stdout & stderr streams)
            val channel = SshService.openShellChannel(
                session = connectedSession,
                terminalType = hostConfig.terminalType.ifEmpty { "xterm-kitty" },
                initialCols = initialCols,
                initialRows = initialRows
            )

            lastPtyCols = initialCols
            lastPtyRows = initialRows
            inputStream = channel.inputStream
            outputStream = channel.outputStream
            shellChannel = channel

            updateStatus(SshConnectionStatus.CONNECTED, null)

            // Start sequential low-latency stdin writer and high-throughput stdout/stderr reader
            startWriting()
            startReading()

            // Run startup command if provided (terminated with CR \r for PTY execution)
            if (hostConfig.startupCommand.isNotEmpty()) {
                sendText(hostConfig.startupCommand.trimEnd('\r', '\n') + "\r")
            }
        } catch (e: Exception) {
            e.printStackTrace()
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
                _stdinBytesFlow.collect { chunk ->
                    if (!isActive || _status.value != SshConnectionStatus.CONNECTED) return@collect
                    out.write(chunk)
                    out.flush()
                    bytesSent += chunk.size
                }
            } catch (e: Exception) {
                if (isActive && _status.value == SshConnectionStatus.CONNECTED) {
                    e.printStackTrace()
                }
            }
        }
    }

    private fun startReading() {
        readJob?.cancel()
        readJob = scope.launch {
            val buffer = ByteArray(32768)
            try {
                val stream = inputStream ?: return@launch
                while (isActive && _status.value == SshConnectionStatus.CONNECTED) {
                    val count = stream.read(buffer, 0, buffer.size)
                    if (count == -1) break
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
                disconnect()
            }
        }
    }

    /**
     * Emits bytes into the Flow-based SSH channel stdin pipeline.
     */
    fun sendBytes(data: ByteArray) {
        if (data.isEmpty()) return
        _stdinBytesFlow.tryEmit(data)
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

    fun resizePty(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        if (cols == lastPtyCols && rows == lastPtyRows) return
        lastPtyCols = cols
        lastPtyRows = rows
        val ch = shellChannel ?: return
        scope.launch {
            try {
                if (ch.isConnected) {
                    ch.setPtySize(cols, rows, widthPx, heightPx)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun disconnect() {
        try {
            readJob?.cancel()
            readJob = null
            writeJob?.cancel()
            writeJob = null
            shellChannel?.disconnect()
            shellChannel = null
            session?.disconnect()
            session = null
            inputStream?.close()
            outputStream?.close()
        } catch (e: Exception) {
            e.printStackTrace()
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

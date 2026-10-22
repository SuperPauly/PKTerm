package com.example.data.ssh

import com.example.data.db.AppDatabase
import com.example.data.model.SshHost
import com.example.data.security.HostKeyPromptDetails
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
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
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private var session: Session? = null
    private var shellChannel: ChannelShell? = null
    private var outputStream: OutputStream? = null
    private var inputStream: InputStream? = null
    private var readJob: Job? = null

    private val _status = MutableStateFlow(SshConnectionStatus.IDLE)
    val status = _status.asStateFlow()

    var lastHandshakeInfo: SshHandshakeInfo? = null
        private set

    var bytesSent: Long = 0L
        private set
    var bytesReceived: Long = 0L
        private set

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

            // Open interactive shell channel via SshService
            val channel = SshService.openShellChannel(
                session = connectedSession,
                terminalType = hostConfig.terminalType.ifEmpty { "xterm-kitty" },
                initialCols = initialCols,
                initialRows = initialRows
            )

            inputStream = channel.inputStream
            outputStream = channel.outputStream
            shellChannel = channel

            updateStatus(SshConnectionStatus.CONNECTED, null)

            // Run startup command if provided
            if (hostConfig.startupCommand.isNotEmpty()) {
                sendText(hostConfig.startupCommand + "\n")
            }

            // Start reading incoming data
            startReading()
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

    private fun startReading() {
        readJob?.cancel()
        readJob = scope.launch {
            val buffer = ByteArray(8192)
            try {
                val stream = inputStream ?: return@launch
                while (isActive && _status.value == SshConnectionStatus.CONNECTED) {
                    val count = stream.read(buffer)
                    if (count == -1) break
                    if (count > 0) {
                        bytesReceived += count
                        onDataReceived(buffer, count)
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

    fun sendBytes(data: ByteArray) {
        scope.launch {
            try {
                outputStream?.let {
                    it.write(data)
                    it.flush()
                    bytesSent += data.size
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun sendText(text: String) {
        sendBytes(text.toByteArray(Charsets.UTF_8))
    }

    fun resizePty(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        try {
            shellChannel?.setPtySize(cols, rows, widthPx, heightPx)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun disconnect() {
        try {
            readJob?.cancel()
            readJob = null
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


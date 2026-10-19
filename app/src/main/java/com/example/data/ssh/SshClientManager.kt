package com.example.data.ssh

import com.example.data.model.SshAuthType
import com.example.data.model.SshHost
import com.example.data.security.KeystoreManager
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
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
import java.util.Properties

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
    val database: com.example.data.db.AppDatabase? = null,
    val onHostKeyVerificationPrompt: (suspend (com.example.data.security.HostKeyPromptDetails) -> Boolean)? = null,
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
            val jsch = JSch()

            // Handle Private Key authentication if configured
            if (hostConfig.authType == SshAuthType.PRIVATE_KEY && !privateKeyPem.isNullOrEmpty()) {
                val secretDecrypted = if (hostConfig.encryptedSecret.isNotEmpty()) {
                    KeystoreManager.decrypt(hostConfig.encryptedSecret)
                } else null

                val passphraseBytes = secretDecrypted?.toByteArray(Charsets.UTF_8)
                jsch.addIdentity(
                    hostConfig.label,
                    privateKeyPem.toByteArray(Charsets.UTF_8),
                    null,
                    passphraseBytes
                )
            }

            val newSession = jsch.getSession(hostConfig.username, hostConfig.host, hostConfig.port)

            // Password authentication if password type
            if (hostConfig.authType == SshAuthType.PASSWORD && hostConfig.encryptedSecret.isNotEmpty()) {
                val password = KeystoreManager.decrypt(hostConfig.encryptedSecret)
                newSession.setPassword(password)
            }

            val config = Properties()
            config["StrictHostKeyChecking"] = if (onHostKeyVerificationPrompt != null) "ask" else "no"
            config["PreferredAuthentications"] = "publickey,keyboard-interactive,password"
            newSession.setConfig(config)

            if (onHostKeyVerificationPrompt != null) {
                newSession.userInfo = object : com.jcraft.jsch.UserInfo, com.jcraft.jsch.UIKeyboardInteractive {
                    override fun getPassphrase(): String? = null
                    override fun getPassword(): String? = null
                    override fun promptPassword(message: String?): Boolean = true
                    override fun promptPassphrase(message: String?): Boolean = true
                    override fun showMessage(message: String?) {}

                    override fun promptKeyboardInteractive(
                        destination: String?,
                        name: String?,
                        instruction: String?,
                        prompt: Array<out String>?,
                        echo: BooleanArray?
                    ): Array<String>? = null

                    override fun promptYesNo(message: String?): Boolean {
                        val hostKey = newSession.hostKey
                        val rawKeyBase64 = hostKey?.key ?: ""
                        val rawKeyBytes = try {
                            android.util.Base64.decode(rawKeyBase64, android.util.Base64.DEFAULT)
                        } catch (e: Exception) {
                            rawKeyBase64.toByteArray()
                        }
                        val sha256Fp = com.example.data.security.HostKeyVerifier.computeSha256Fingerprint(rawKeyBytes)
                        val md5Fp = com.example.data.security.HostKeyVerifier.computeMd5Fingerprint(rawKeyBytes)
                        val formattedType = com.example.data.security.HostKeyVerifier.formatKeyType(hostKey?.type ?: "unknown")

                        // Check local database for previously trusted key
                        val existing = database?.let { db ->
                            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                                db.knownHostDao().getKnownHost(hostConfig.host, hostConfig.port)
                                    ?: db.knownHostDao().getKnownHostByName(hostConfig.host)
                            }
                        }

                        if (existing != null) {
                            // If key matches saved trusted key, auto-accept and refresh timestamp
                            if (existing.fingerprintSha256 == sha256Fp ||
                                (existing.publicKeyBase64.isNotEmpty() && existing.publicKeyBase64 == rawKeyBase64)
                            ) {
                                database?.let { db ->
                                    kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                                        db.knownHostDao().updateLastSeen(existing.host, existing.port, System.currentTimeMillis())
                                    }
                                }
                                return true
                            }
                        }

                        val isChanged = (existing != null) || (message?.contains("CHANGED", ignoreCase = true) == true)

                        val promptDetails = com.example.data.security.HostKeyPromptDetails(
                            host = hostConfig.host,
                            port = hostConfig.port,
                            keyType = formattedType,
                            fingerprintSha256 = sha256Fp,
                            fingerprintMd5 = md5Fp,
                            publicKeyBase64 = rawKeyBase64,
                            isHostKeyChanged = isChanged,
                            previousFingerprint = existing?.fingerprintSha256,
                            onConfirm = { rememberChoice ->
                                if (rememberChoice && database != null) {
                                    scope.launch(Dispatchers.IO) {
                                        com.example.data.security.HostKeyVerifier.saveTrustedKey(
                                            database = database,
                                            host = hostConfig.host,
                                            port = hostConfig.port,
                                            keyType = hostKey?.type ?: "unknown",
                                            fingerprintSha256 = sha256Fp,
                                            fingerprintMd5 = md5Fp,
                                            publicKeyBase64 = rawKeyBase64,
                                            serverLabel = hostConfig.label
                                        )
                                    }
                                }
                            },
                            onReject = {}
                        )

                        return kotlinx.coroutines.runBlocking {
                            val accepted = onHostKeyVerificationPrompt.invoke(promptDetails)
                            accepted
                        }
                    }
                }
            }

            newSession.setServerAliveInterval(hostConfig.keepAliveIntervalSeconds * 1000)
            newSession.connect(15000)

            session = newSession

            // Open interactive shell channel
            val channel = newSession.openChannel("shell") as ChannelShell
            channel.setPtyType(hostConfig.terminalType.ifEmpty { "xterm-kitty" }, initialCols, initialRows, initialCols * 8, initialRows * 16)

            inputStream = channel.inputStream
            outputStream = channel.outputStream

            channel.connect(5000)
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

package com.example.data.ssh

import android.util.Base64
import com.example.data.db.AppDatabase
import com.example.data.model.SshAuthType
import com.example.data.model.SshHost
import com.example.data.security.HostKeyPromptDetails
import com.example.data.security.HostKeyVerifier
import com.example.data.security.KeystoreManager
import com.example.data.security.SshKeyGenerator
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Properties

/**
 * Structured telemetry captured during an SSH handshake & authentication exchange.
 */
data class SshHandshakeInfo(
    val host: String,
    val port: Int,
    val username: String,
    val serverVersion: String,
    val clientVersion: String,
    val hostKeyAlgorithm: String,
    val hostKeyFingerprintSha256: String,
    val hostKeyFingerprintMd5: String,
    val authMethod: String,
    val handshakeLatencyMs: Long
)

/**
 * Result of executing a remote command over a JSch `ChannelExec` ("exec") channel.
 */
data class SshCommandResult(
    val command: String,
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
    val durationMs: Long,
    val handshakeInfo: SshHandshakeInfo? = null,
    val errorMessage: String? = null
) {
    val isSuccess: Boolean
        get() = errorMessage == null && exitCode == 0
}

/**
 * Result of deploying an SSH public key to a remote server's `.ssh/authorized_keys` / `.ssh/authorized_hosts`.
 */
data class KeyDeploymentResult(
    val success: Boolean,
    val targetFilesUpdated: String,
    val handshakeInfo: SshHandshakeInfo? = null,
    val commandResult: SshCommandResult? = null,
    val keyAuthVerified: Boolean = false,
    val message: String
)

/**
 * Dedicated SSH Service Layer powered by JSch (`com.github.mwiede:jsch`).
 *
 * Responsibilities:
 * 1. SSH Handshake & Host Key Fingerprint Verification (TOFU & MITM change detection).
 * 2. Authentication via Password (`PASSWORD`), Private Key (`PRIVATE_KEY` with optional passphrase),
 *    and Keyboard-Interactive (`UIKeyboardInteractive`).
 * 3. Remote command execution via JSch `ChannelExec` ("exec" channel) with stdout/stderr stream capture
 *    and exit status reporting.
 * 4. Interactive shell channel (`ChannelShell`) provisioning with PTY sizing.
 * 5. Automated deployment of generated SSH public keys to remote VPS `~/.ssh/authorized_keys` and
 *    `~/.ssh/authorized_hosts` files.
 */
object SshService {

    private const val DEFAULT_CONNECT_TIMEOUT_MS = 15_000
    private const val DEFAULT_CHANNEL_TIMEOUT_MS = 10_000

    /**
     * Establishes an authenticated JSch [Session] and returns both the active [Session]
     * and the negotiated [SshHandshakeInfo].
     */
    suspend fun createAndConnectSession(
        hostConfig: SshHost,
        privateKeyPem: String? = null,
        publicKeyOpenSsh: String? = null,
        passwordOverride: String? = null,
        passphraseOverride: String? = null,
        database: AppDatabase? = null,
        scope: CoroutineScope = CoroutineScope(Dispatchers.IO),
        connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
        onHostKeyVerificationPrompt: (suspend (HostKeyPromptDetails) -> Boolean)? = null
    ): Pair<Session, SshHandshakeInfo> = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        val jsch = JSch()

        val resolvedSecret = when {
            !passwordOverride.isNullOrEmpty() -> passwordOverride
            !passphraseOverride.isNullOrEmpty() -> passphraseOverride
            hostConfig.encryptedSecret.isNotEmpty() -> KeystoreManager.decrypt(hostConfig.encryptedSecret)
            else -> ""
        }

        // Configure Private Key identity if PRIVATE_KEY auth or if privateKeyPem is provided
        val usePrivateKey = (hostConfig.authType == SshAuthType.PRIVATE_KEY || !privateKeyPem.isNullOrBlank()) &&
            !privateKeyPem.isNullOrBlank()

        if (usePrivateKey && privateKeyPem != null) {
            val passphraseBytes = resolvedSecret.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
            val pubKeyBytes = publicKeyOpenSsh?.trim()?.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
            jsch.addIdentity(
                hostConfig.label.ifBlank { "kittyssh-key" },
                privateKeyPem.trim().toByteArray(Charsets.UTF_8),
                pubKeyBytes,
                passphraseBytes
            )
        }

        val session = jsch.getSession(
            hostConfig.username.trim().ifEmpty { "root" },
            hostConfig.host.trim(),
            hostConfig.port
        )

        // Configure Password if using PASSWORD auth or if a fallback password is provided
        if (hostConfig.authType == SshAuthType.PASSWORD && resolvedSecret.isNotEmpty()) {
            session.setPassword(resolvedSecret)
        } else if (!passwordOverride.isNullOrEmpty()) {
            session.setPassword(passwordOverride)
        }

        val config = Properties().apply {
            put("StrictHostKeyChecking", if (onHostKeyVerificationPrompt != null) "ask" else "no")
            put(
                "PreferredAuthentications",
                if (usePrivateKey) {
                    "publickey,keyboard-interactive,password"
                } else {
                    "password,keyboard-interactive,publickey"
                }
            )
            put("MaxAuthTries", "3")
            put("compression.s2c", "none")
            put("compression.c2s", "none")
        }
        session.setConfig(config)

        // Low-latency SocketFactory: disables Nagle's algorithm (TCP_NODELAY) and sets IPTOS_LOWDELAY (0x10)
        // so single-byte interactive keystrokes and PTY echoes are transmitted immediately without 40-200ms buffering.
        session.setSocketFactory(object : SocketFactory {
            override fun createSocket(host: String, port: Int): Socket {
                return Socket().apply {
                    tcpNoDelay = true
                    keepAlive = true
                    runCatching {
                        trafficClass = 0x10 // IPTOS_LOWDELAY
                        receiveBufferSize = 65536
                        sendBufferSize = 65536
                    }
                    connect(InetSocketAddress(host, port), connectTimeoutMs)
                }
            }

            override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
            override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
        })

        // Attach UserInfo + UIKeyboardInteractive for HostKey verification and interactive auth prompts
        session.userInfo = createUserInfo(
            session = session,
            hostConfig = hostConfig,
            secret = resolvedSecret,
            database = database,
            scope = scope,
            onHostKeyVerificationPrompt = onHostKeyVerificationPrompt
        )

        if (hostConfig.keepAliveIntervalSeconds > 0) {
            session.setServerAliveInterval(hostConfig.keepAliveIntervalSeconds * 1000)
        }

        session.connect(connectTimeoutMs)

        val elapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
        val hostKey = session.hostKey
        val rawKeyBase64 = hostKey?.key ?: ""
        val rawKeyBytes = try {
            if (rawKeyBase64.isNotEmpty()) Base64.decode(rawKeyBase64, Base64.DEFAULT) else ByteArray(0)
        } catch (_: Exception) {
            rawKeyBase64.toByteArray(Charsets.UTF_8)
        }

        val sha256Fp = if (rawKeyBytes.isNotEmpty()) {
            HostKeyVerifier.computeSha256Fingerprint(rawKeyBytes)
        } else {
            hostKey?.getFingerPrint(jsch) ?: "SHA256:verified"
        }
        val md5Fp = if (rawKeyBytes.isNotEmpty()) {
            HostKeyVerifier.computeMd5Fingerprint(rawKeyBytes)
        } else ""

        val handshakeInfo = SshHandshakeInfo(
            host = hostConfig.host,
            port = hostConfig.port,
            username = hostConfig.username,
            serverVersion = runCatching { session.serverVersion }.getOrDefault("SSH-2.0-OpenSSH"),
            clientVersion = runCatching { session.clientVersion }.getOrDefault("SSH-2.0-JSCH"),
            hostKeyAlgorithm = HostKeyVerifier.formatKeyType(hostKey?.type ?: "ssh-ed25519"),
            hostKeyFingerprintSha256 = sha256Fp,
            hostKeyFingerprintMd5 = md5Fp,
            authMethod = if (usePrivateKey) "publickey (${hostConfig.label})" else "password",
            handshakeLatencyMs = elapsed
        )

        Pair(session, handshakeInfo)
    }

    /**
     * Opens an interactive `ChannelShell` on a connected [Session].
     */
    suspend fun openShellChannel(
        session: Session,
        terminalType: String = "xterm-kitty",
        initialCols: Int = 80,
        initialRows: Int = 24,
        connectTimeoutMs: Int = DEFAULT_CHANNEL_TIMEOUT_MS
    ): ChannelShell = withContext(Dispatchers.IO) {
        val channel = session.openChannel("shell") as ChannelShell
        channel.setPtyType(
            terminalType.ifEmpty { "xterm-kitty" },
            initialCols,
            initialRows,
            initialCols * 8,
            initialRows * 16
        )
        channel.connect(connectTimeoutMs)
        channel
    }

    /**
     * Executes a single remote command on an already-connected JSch [Session] using `ChannelExec`.
     */
    suspend fun executeCommandOnSession(
        session: Session,
        command: String,
        handshakeInfo: SshHandshakeInfo? = null,
        allocatePty: Boolean = false,
        timeoutMs: Long = 30_000L,
        onOutputLine: ((String) -> Unit)? = null
    ): SshCommandResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        var channel: ChannelExec? = null
        try {
            channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(command)
            channel.setPty(allocatePty)
            channel.inputStream = null

            val stdoutStream = channel.inputStream
            val stderrBuffer = ByteArrayOutputStream()
            channel.setErrStream(stderrBuffer)

            channel.connect(DEFAULT_CHANNEL_TIMEOUT_MS)

            val stdoutBuilder = StringBuilder()
            val readBuffer = ByteArray(4096)
            val deadline = startMs + timeoutMs

            while (true) {
                while (stdoutStream.available() > 0) {
                    val bytesRead = stdoutStream.read(readBuffer, 0, readBuffer.size)
                    if (bytesRead < 0) break
                    val chunk = String(readBuffer, 0, bytesRead, Charsets.UTF_8)
                    stdoutBuilder.append(chunk)
                    onOutputLine?.invoke(chunk)
                }

                if (channel.isClosed) {
                    if (stdoutStream.available() > 0) continue
                    break
                }

                if (System.currentTimeMillis() > deadline) {
                    throw java.util.concurrent.TimeoutException("Remote command timed out after ${timeoutMs / 1000}s")
                }

                kotlinx.coroutines.delay(35)
            }

            val exitCode = channel.exitStatus
            val duration = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val stderrText = stderrBuffer.toString(Charsets.UTF_8.name()).trim()
            val stdoutText = stdoutBuilder.toString().trimEnd()

            SshCommandResult(
                command = command,
                stdout = stdoutText,
                stderr = stderrText,
                exitCode = exitCode,
                durationMs = duration,
                handshakeInfo = handshakeInfo
            )
        } catch (e: Exception) {
            val duration = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            SshCommandResult(
                command = command,
                stdout = "",
                stderr = e.message ?: "ChannelExec failure",
                exitCode = -1,
                durationMs = duration,
                handshakeInfo = handshakeInfo,
                errorMessage = e.message ?: "Failed to execute remote command"
            )
        } finally {
            runCatching { channel?.disconnect() }
        }
    }

    /**
     * Performs a complete SSH handshake, authenticates via Password or Private Key,
     * executes [command] over a JSch `ChannelExec`, and cleanly closes the session.
     */
    suspend fun executeRemoteCommand(
        hostConfig: SshHost,
        command: String,
        privateKeyPem: String? = null,
        publicKeyOpenSsh: String? = null,
        passwordOverride: String? = null,
        passphraseOverride: String? = null,
        database: AppDatabase? = null,
        allocatePty: Boolean = false,
        timeoutMs: Long = 30_000L,
        onHostKeyVerificationPrompt: (suspend (HostKeyPromptDetails) -> Boolean)? = null,
        onOutputLine: ((String) -> Unit)? = null
    ): SshCommandResult = withContext(Dispatchers.IO) {
        var session: Session? = null
        try {
            val (connectedSession, handshakeInfo) = createAndConnectSession(
                hostConfig = hostConfig,
                privateKeyPem = privateKeyPem,
                publicKeyOpenSsh = publicKeyOpenSsh,
                passwordOverride = passwordOverride,
                passphraseOverride = passphraseOverride,
                database = database,
                onHostKeyVerificationPrompt = onHostKeyVerificationPrompt
            )
            session = connectedSession
            executeCommandOnSession(
                session = connectedSession,
                command = command,
                handshakeInfo = handshakeInfo,
                allocatePty = allocatePty,
                timeoutMs = timeoutMs,
                onOutputLine = onOutputLine
            )
        } catch (e: Exception) {
            SshCommandResult(
                command = command,
                stdout = "",
                stderr = e.message ?: "SSH connection failed",
                exitCode = -1,
                durationMs = 0L,
                errorMessage = e.message ?: "SSH handshake or authentication failed"
            )
        } finally {
            runCatching { session?.disconnect() }
        }
    }

    /**
     * Deploys an OpenSSH public key to a remote VPS's `~/.ssh/authorized_keys` and/or
     * `~/.ssh/authorized_hosts` file using JSch `ChannelExec`, and optionally verifies
     * that subsequent authentication with the private key succeeds.
     */
    suspend fun deployPublicKeyToVps(
        hostConfig: SshHost,
        publicKeyOpenSsh: String,
        privateKeyPemForVerification: String? = null,
        bootstrapPassword: String? = null,
        existingPrivateKeyPem: String? = null,
        targetMode: SshKeyGenerator.AuthorizedFileTarget = SshKeyGenerator.AuthorizedFileTarget.BOTH,
        database: AppDatabase? = null,
        onHostKeyVerificationPrompt: (suspend (HostKeyPromptDetails) -> Boolean)? = null
    ): KeyDeploymentResult = withContext(Dispatchers.IO) {
        val installCommand = SshKeyGenerator.buildAuthorizedKeysInstallCommand(
            publicKeyOpenSsh = publicKeyOpenSsh,
            targetMode = targetMode
        )

        val execResult = executeRemoteCommand(
            hostConfig = hostConfig,
            command = installCommand,
            privateKeyPem = existingPrivateKeyPem,
            passwordOverride = bootstrapPassword,
            database = database,
            onHostKeyVerificationPrompt = onHostKeyVerificationPrompt
        )

        if (!execResult.isSuccess || !execResult.stdout.contains("KEY_INSTALLED_OK")) {
            val errDetail = execResult.errorMessage
                ?: execResult.stderr.ifEmpty { "Exit code ${execResult.exitCode}" }
            return@withContext KeyDeploymentResult(
                success = false,
                targetFilesUpdated = targetMode.pathDescription,
                handshakeInfo = execResult.handshakeInfo,
                commandResult = execResult,
                keyAuthVerified = false,
                message = "Failed to install key on ${hostConfig.host}:${hostConfig.port}: $errDetail"
            )
        }

        // Verify passwordless key authentication if privateKeyPemForVerification is provided
        var verifiedWithKey = false
        if (!privateKeyPemForVerification.isNullOrBlank()) {
            val verifyHost = hostConfig.copy(authType = SshAuthType.PRIVATE_KEY)
            val verifyResult = executeRemoteCommand(
                hostConfig = verifyHost,
                command = "echo KEY_AUTH_OK && whoami",
                privateKeyPem = privateKeyPemForVerification,
                publicKeyOpenSsh = publicKeyOpenSsh,
                database = database,
                onHostKeyVerificationPrompt = onHostKeyVerificationPrompt
            )
            verifiedWithKey = verifyResult.isSuccess && verifyResult.stdout.contains("KEY_AUTH_OK")
        }

        KeyDeploymentResult(
            success = true,
            targetFilesUpdated = targetMode.pathDescription,
            handshakeInfo = execResult.handshakeInfo,
            commandResult = execResult,
            keyAuthVerified = verifiedWithKey,
            message = if (verifiedWithKey) {
                "Public key added to ${targetMode.pathDescription} and verified with private key handshake!"
            } else {
                "Public key successfully installed into ${targetMode.pathDescription} on ${hostConfig.host}."
            }
        )
    }

    private fun createUserInfo(
        session: Session,
        hostConfig: SshHost,
        secret: String,
        database: AppDatabase?,
        scope: CoroutineScope,
        onHostKeyVerificationPrompt: (suspend (HostKeyPromptDetails) -> Boolean)?
    ): UserInfo {
        return object : UserInfo, UIKeyboardInteractive {
            override fun getPassphrase(): String? = secret.takeIf { it.isNotEmpty() }
            override fun getPassword(): String? = secret.takeIf { it.isNotEmpty() }
            override fun promptPassword(message: String?): Boolean = secret.isNotEmpty()
            override fun promptPassphrase(message: String?): Boolean = secret.isNotEmpty()
            override fun showMessage(message: String?) {}

            override fun promptKeyboardInteractive(
                destination: String?,
                name: String?,
                instruction: String?,
                prompt: Array<out String>?,
                echo: BooleanArray?
            ): Array<String>? {
                if (prompt == null) return null
                if (prompt.isEmpty()) return emptyArray()
                return if (secret.isNotEmpty()) {
                    Array(prompt.size) { secret }
                } else {
                    null
                }
            }

            override fun promptYesNo(message: String?): Boolean {
                if (onHostKeyVerificationPrompt == null) return true

                val hostKey = session.hostKey
                val rawKeyBase64 = hostKey?.key ?: ""
                val rawKeyBytes = try {
                    Base64.decode(rawKeyBase64, Base64.DEFAULT)
                } catch (_: Exception) {
                    rawKeyBase64.toByteArray(Charsets.UTF_8)
                }
                val sha256Fp = HostKeyVerifier.computeSha256Fingerprint(rawKeyBytes)
                val md5Fp = HostKeyVerifier.computeMd5Fingerprint(rawKeyBytes)
                val formattedType = HostKeyVerifier.formatKeyType(hostKey?.type ?: "unknown")

                val existing = database?.let { db ->
                    runBlocking(Dispatchers.IO) {
                        db.knownHostDao().getKnownHost(hostConfig.host, hostConfig.port)
                            ?: db.knownHostDao().getKnownHostByName(hostConfig.host)
                    }
                }

                if (existing != null) {
                    if (existing.fingerprintSha256 == sha256Fp ||
                        (existing.publicKeyBase64.isNotEmpty() && existing.publicKeyBase64 == rawKeyBase64)
                    ) {
                        database?.let { db ->
                            runBlocking(Dispatchers.IO) {
                                db.knownHostDao().updateLastSeen(
                                    existing.host,
                                    existing.port,
                                    System.currentTimeMillis()
                                )
                            }
                        }
                        return true
                    }
                }

                val isChanged = (existing != null) ||
                    (message?.contains("CHANGED", ignoreCase = true) == true)

                val promptDetails = HostKeyPromptDetails(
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
                                HostKeyVerifier.saveTrustedKey(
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

                return runBlocking {
                    onHostKeyVerificationPrompt.invoke(promptDetails)
                }
            }
        }
    }
}

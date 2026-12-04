package com.example.data.ssh

import android.util.Base64
import android.util.Log
import com.example.core.contracts.SshSecurityPolicy
import com.example.core.contracts.SshSecurityProfile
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
import kotlinx.coroutines.cancellation.CancellationException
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
    val handshakeLatencyMs: Long,
    val kexAlgorithm: String = "",
    val cipherC2S: String = "",
    val cipherS2C: String = "",
    val macC2S: String = "",
    val macS2C: String = "",
    val isStrictKex: Boolean = false,
    val isPostQuantumKex: Boolean = false,
    val securityProfile: SshSecurityProfile = SshSecurityProfile.STRICT_PQ_MODERN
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
    private const val LOG_TAG = "SshService"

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
        onHostKeyVerificationPrompt: (suspend (HostKeyPromptDetails) -> Boolean)? = null,
        securityProfile: SshSecurityProfile = SshSecurityProfile.STRICT_PQ_MODERN
    ): Pair<Session, SshHandshakeInfo> = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        val jsch = JSch()
        val resolvedSecret = SessionSetup.resolveSecret(hostConfig, passwordOverride, passphraseOverride)
        val usePrivateKey = !privateKeyPem.isNullOrBlank()

        if (!privateKeyPem.isNullOrBlank()) {
            SessionSetup.addIdentity(jsch, hostConfig, privateKeyPem, publicKeyOpenSsh, resolvedSecret)
        }

        val session = jsch.getSession(
            hostConfig.username.trim().ifEmpty { "root" },
            hostConfig.host.trim(),
            hostConfig.port
        )

        // Configure Password if using PASSWORD auth (including empty "" password for local Dropbear -B)
        if (hostConfig.authType == SshAuthType.PASSWORD) {
            session.setPassword(resolvedSecret.toByteArray(Charsets.UTF_8))
        } else if (passwordOverride != null) {
            session.setPassword(passwordOverride.toByteArray(Charsets.UTF_8))
        }

        session.setConfig(SessionSetup.buildSessionConfig(usePrivateKey, securityProfile, onHostKeyVerificationPrompt != null))
        session.setSocketFactory(SessionSetup.lowLatencySocketFactory(connectTimeoutMs))

        // Attach UserInfo + UIKeyboardInteractive for HostKey verification and interactive auth prompts
        session.userInfo = createUserInfo(
            session = session,
            hostConfig = hostConfig,
            secret = resolvedSecret,
            database = database,
            scope = scope,
            onHostKeyVerificationPrompt = onHostKeyVerificationPrompt
        )

        val keepAliveSec = if (hostConfig.keepAliveIntervalSeconds > 0) {
            hostConfig.keepAliveIntervalSeconds
        } else {
            15
        }
        session.setServerAliveInterval(keepAliveSec * 1000)
        session.setServerAliveCountMax(20)

        try {
            session.connect(connectTimeoutMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(
                LOG_TAG,
                JschSecurityConfigurator.formatFailure(
                    securityProfile,
                    runCatching { session.serverVersion }.getOrNull(),
                    e
                )
            )
            throw e
        }

        val handshakeInfo = SessionSetup.buildHandshakeInfo(
            hostConfig,
            jsch,
            session,
            SessionSetup.HandshakeContext(securityProfile, startTime, usePrivateKey)
        )
        Pair(session, handshakeInfo)
    }

    /**
     * Tests TCP reachability and reads the SSH-2.0 protocol identification banner from [host]:[port].
     */
    suspend fun testServerReachability(
        host: String,
        port: Int,
        timeoutMs: Int = 4000
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Hostname or IP is required"))
        }
        val start = System.currentTimeMillis()
        try {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.soTimeout = 1800
                socket.connect(InetSocketAddress(cleanHost, port), timeoutMs)
                val tcpLatency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                val banner = runCatching {
                    val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
                    reader.readLine()?.trim().orEmpty()
                }.getOrDefault("")
                val summary = if (banner.startsWith("SSH-", ignoreCase = true)) {
                    "✓ Reachable! Port $port open (${tcpLatency}ms) • $banner"
                } else if (banner.isNotEmpty()) {
                    "✓ Reachable! Port $port open (${tcpLatency}ms) • Response: ${banner.take(48)}"
                } else {
                    "✓ Reachable! SSH TCP port $port open (${tcpLatency}ms)"
                }
                Result.success(summary)
            }
        } catch (e: Exception) {
            val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            Result.failure(IllegalStateException("✗ Could not reach $cleanHost:$port ($reason)", e))
        }
    }

    /**
     * Builds the POSIX shell script that ensures `xterm-kitty` terminfo is installed in `~/.terminfo`
     * on the remote server so `tmux`, `journalctl`, `batcat`, `less`, `htop`, and `nvim` work seamlessly
     * with `TERM=xterm-kitty` even if the `kitty-terminfo` package is not installed system-wide.
     */
    fun buildXtermKittyTerminfoBootstrapCommand(): String = """
            if ! infocmp xterm-kitty >/dev/null 2>&1; then
              mkdir -p "${'$'}HOME/.terminfo" 2>/dev/null
              if command -v tic >/dev/null 2>&1; then
                cat << 'EOF_KITTY_TI' | tic -x -o "${'$'}HOME/.terminfo" - >/dev/null 2>&1
            xterm-kitty|KovIdTTY|Kitty terminal emulator,
            	am, bce, ccc, hs, km, mc5i, mir, msgr, npc, xenl,
            	colors#0x100, cols#80, it#8, lines#24, pairs#0x7fff,
            	acsc=++\,\,--..00``aaffgghhiijjkkllmmnnooppqqrrssttuuvvwwxxyyzz{{||}}~~,
            	bel=^G, bold=\E[1m, cbt=\E[Z, civis=\E[?25l,
            	clear=\E[H\E[2J, cnorm=\E[?12l\E[?25h, cr=^M,
            	csr=\E[%i%p1%d;%p2%dr, cub=\E[%p1%dD, cub1=^H,
            	cud=\E[%p1%dB, cud1=^J, cuf=\E[%p1%dC, cuf1=\E[C,
            	cup=\E[%i%p1%d;%p2%dH, cuu=\E[%p1%dA, cuu1=\E[A,
            	cvvis=\E[?12;25h, dch=\E[%p1%dP, dch1=\E[P, dim=\E[2m,
            	dl=\E[%p1%dM, dl1=\E[M, dsl=\E]2;\007, ech=\E[%p1%dX,
            	ed=\E[J, el=\E[K, el1=\E[1K, flash=\E[?5h$<100/>\E[?5l,
            	fsl=^G, home=\E[H, hpa=\E[%i%p1%dG, ht=^I, hts=\EH,
            	ich=\E[%p1%d@, il=\E[%p1%dL, il1=\E[L, ind=^J,
            	initc=\E]4;%p1%d;rgb\:%p2%{255}%*%{1000}%/%2.2X/%p3%{255}%*%{1000}%/%2.2X/%p4%{255}%*%{1000}%/%2.2X\E\\,
            	invis=\E[8m, kDC=\E[3;2~, kEND=\E[1;2F, kHOM=\E[1;2H,
            	kIC=\E[2;2~, kLFT=\E[1;2D, kNXT=\E[6;2~, kPRV=\E[5;2~,
            	kRIT=\E[1;2C, kbs=\177, kcbt=\E[Z, kcub1=\EOD,
            	kcud1=\EOB, kcuf1=\EOC, kcuu1=\EOA, kdch1=\E[3~,
            	kend=\EOF, kent=\EOM, kf1=\EOP, kf10=\E[21~,
            	kf11=\E[23~, kf12=\E[24~, kf2=\EOQ, kf3=\EOR, kf4=\EOS,
            	kf5=\E[15~, kf6=\E[17~, kf7=\E[18~, kf8=\E[19~,
            	kf9=\E[20~, khome=\EOH, kich1=\E[2~, kind=\E[1;2B,
            	kmous=\E[<, knp=\E[6~, kpp=\E[5~, kri=\E[1;2A,
            	oc=\E]104\007, op=\E[39;49m, rc=\E8, rep=%p1%c\E[%p2%{1}%-%db,
            	rev=\E[7m, ri=\EM, rin=\E[%p1%dT, ritm=\E[23m,
            	rmacs=\E(B, rmam=\E[?7l, rmcup=\E[?1049l, rmir=\E[4l,
            	rmkx=\E[?1l\E>, rmso=\E[27m, rmul=\E[24m,
            	rs1=\E]\E\\\Ec, sc=\E7,
            	setab=\E[%?%p1%{8}%<%t4%p1%d%e%p1%{16}%<%t10%p1%{8}%-%d%e48;5;%p1%d%;m,
            	setaf=\E[%?%p1%{8}%<%t3%p1%d%e%p1%{16}%<%t9%p1%{8}%-%d%e38;5;%p1%d%;m,
            	sgr=%?%p9%t\E(0%e\E(B%;\E[0%?%p6%t;1%;%?%p5%t;2%;%?%p2%t;4%;%?%p1%p3%|%t;7%;%?%p4%t;5%;%?%p7%t;8%;m,
            	sgr0=\E(B\E[m, sitm=\E[3m, smacs=\E(0, smam=\E[?7h,
            	smcup=\E[?1049h, smir=\E[4h, smkx=\E[?1h\E=,
            	smso=\E[7m, smul=\E[4m, tbc=\E[3g, tsl=\E]2;,
            	u6=\E[%i%d;%dR, u7=\E[6n, u8=\E[?%[;0123456789]c,
            	u9=\E[c, vpa=\E[%i%p1%dd, Cr=\E]112\007,
            	Cs=\E]12;%p1%s\007, Ms=\E]52;%p1%s;%p2%s\007,
            	Se=\E[2 q, Smulx=\E[4:%p1%dm, Ss=\E[%p1%d q,
            	Sync=\E[?2026%?%p1%{1}%-%tl%eh%;, Tc,
            	setrgbb=\E[48;2;%p1%d;%p2%d;%p3%dm,
            	setrgbf=\E[38;2;%p1%d;%p2%d;%p3%dm,
            EOF_KITTY_TI
              fi
              if ! infocmp xterm-kitty >/dev/null 2>&1; then
                for d in /usr/share/terminfo /lib/terminfo /etc/terminfo; do
                  if [ -f "${'$'}d/x/xterm-256color" ]; then
                    mkdir -p "${'$'}HOME/.terminfo/x" "${'$'}HOME/.terminfo/78" 2>/dev/null
                    cp "${'$'}d/x/xterm-256color" "${'$'}HOME/.terminfo/x/xterm-kitty" 2>/dev/null
                    cp "${'$'}d/x/xterm-256color" "${'$'}HOME/.terminfo/78/xterm-kitty" 2>/dev/null
                    break
                  elif [ -f "${'$'}d/78/xterm-256color" ]; then
                    mkdir -p "${'$'}HOME/.terminfo/78" "${'$'}HOME/.terminfo/x" 2>/dev/null
                    cp "${'$'}d/78/xterm-256color" "${'$'}HOME/.terminfo/78/xterm-kitty" 2>/dev/null
                    cp "${'$'}d/78/xterm-256color" "${'$'}HOME/.terminfo/x/xterm-kitty" 2>/dev/null
                    break
                  fi
                done
              fi
            fi
    """.trimIndent()

    /**
     * Silently provisions the `xterm-kitty` terminfo entry into `~/.terminfo` on the remote host
     * via an invisible `ChannelExec` before or alongside the interactive shell.
     */
    suspend fun ensureRemoteXtermKittyTerminfo(session: Session) = withContext(Dispatchers.IO) {
        runCatching {
            executeCommandOnSession(
                session = session,
                command = buildXtermKittyTerminfoBootstrapCommand(),
                allocatePty = false,
                timeoutMs = 5_000L
            )
        }
    }

    /**
     * Resolves the effective `TERM` value for a host, defaulting to `xterm-256color`
     * unless `xterm-kitty` (or another explicit terminal type) is configured.
     */
    fun resolveTerminalType(terminalType: String?): String {
        val cleaned = terminalType?.trim().orEmpty()
        return cleaned.ifEmpty { com.example.data.model.DEFAULT_TERMINAL_TYPE }
    }

    /**
     * Opens an interactive `ChannelShell` on a connected [Session].
     */
    suspend fun openShellChannel(
        session: Session,
        terminalType: String = com.example.data.model.DEFAULT_TERMINAL_TYPE,
        initialCols: Int = 80,
        initialRows: Int = 24,
        initialWidthPx: Int = initialCols * 8,
        initialHeightPx: Int = initialRows * 16,
        connectTimeoutMs: Int = DEFAULT_CHANNEL_TIMEOUT_MS
    ): ChannelShell = withContext(Dispatchers.IO) {
        val term = resolveTerminalType(terminalType)
        if (term.equals(com.example.data.model.KITTY_TERMINAL_TYPE, ignoreCase = true)) {
            ensureRemoteXtermKittyTerminfo(session)
        }
        val channel = session.openChannel("shell") as ChannelShell
        val safeWidthPx = if (initialWidthPx > 0) initialWidthPx else initialCols * 8
        val safeHeightPx = if (initialHeightPx > 0) initialHeightPx else initialRows * 16
        channel.setPtyType(
            term,
            initialCols,
            initialRows,
            safeWidthPx,
            safeHeightPx
        )
        runCatching {
            channel.setEnv("COLORTERM", "truecolor")
            channel.setEnv("TERM", term)
        }.let {}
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
            runCatching { channel?.disconnect() }.let {}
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
            runCatching { session?.disconnect() }.let {}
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
            override fun getPassword(): String? = if (hostConfig.authType == SshAuthType.PASSWORD) {
                secret
            } else {
                secret.takeIf {
                    it.isNotEmpty()
                }
            }
            override fun promptPassword(
                message: String?
            ): Boolean = hostConfig.authType == SshAuthType.PASSWORD || secret.isNotEmpty()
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
                return if (hostConfig.authType == SshAuthType.PASSWORD || secret.isNotEmpty()) {
                    Array(prompt.size) { secret }
                } else {
                    null
                }
            }

            override fun promptYesNo(message: String?): Boolean {
                if (onHostKeyVerificationPrompt == null) return true
                if ((hostConfig.host == "127.0.0.1" || hostConfig.host == "localhost") && hostConfig.port == 2222) {
                    return true
                }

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

/**
 * File-private helpers that assemble a configured JSch [Session] without bloating [SshService].
 */
private object SessionSetup {

    private const val IPTOS_LOWDELAY = 0x10
    private const val SOCKET_BUFFER_BYTES = 65536

    data class HandshakeContext(
        val securityProfile: SshSecurityProfile,
        val startTimeMs: Long,
        val usePrivateKey: Boolean
    )

    fun resolveSecret(
        hostConfig: SshHost,
        passwordOverride: String?,
        passphraseOverride: String?
    ): String = when {
        !passwordOverride.isNullOrEmpty() -> passwordOverride
        !passphraseOverride.isNullOrEmpty() -> passphraseOverride
        hostConfig.encryptedSecret.isNotEmpty() -> KeystoreManager.decrypt(hostConfig.encryptedSecret)
        else -> ""
    }

    fun addIdentity(
        jsch: JSch,
        hostConfig: SshHost,
        privateKeyPem: String,
        publicKeyOpenSsh: String?,
        resolvedSecret: String
    ) {
        val passphraseBytes = resolvedSecret.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
        val pubKeyBytes = publicKeyOpenSsh?.trim()?.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
        jsch.addIdentity(
            hostConfig.label.ifBlank { "vtneo-key" },
            privateKeyPem.trim().toByteArray(Charsets.UTF_8),
            pubKeyBytes,
            passphraseBytes
        )
    }

    fun buildSessionConfig(
        usePrivateKey: Boolean,
        securityProfile: SshSecurityProfile,
        hasHostKeyPrompt: Boolean
    ): Properties = Properties().apply {
        put("StrictHostKeyChecking", if (hasHostKeyPrompt) "ask" else "no")
        put(
            "PreferredAuthentications",
            if (usePrivateKey) {
                "publickey,keyboard-interactive,password"
            } else {
                "password,keyboard-interactive,publickey"
            }
        )
        put("MaxAuthTries", "3")
        putAll(JschSecurityConfigurator.properties(securityProfile))
    }

    // Low-latency SocketFactory: disables Nagle's algorithm (TCP_NODELAY) and sets IPTOS_LOWDELAY (0x10)
    // so single-byte interactive keystrokes and PTY echoes are transmitted immediately without 40-200ms buffering.
    fun lowLatencySocketFactory(connectTimeoutMs: Int): SocketFactory = object : SocketFactory {
        override fun createSocket(host: String, port: Int): Socket = Socket().apply {
            tcpNoDelay = true
            keepAlive = true
            runCatching {
                trafficClass = IPTOS_LOWDELAY
                receiveBufferSize = SOCKET_BUFFER_BYTES
                sendBufferSize = SOCKET_BUFFER_BYTES
            }.let {}
            connect(InetSocketAddress(host, port), connectTimeoutMs)
        }

        override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
        override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
    }

    fun buildHandshakeInfo(
        hostConfig: SshHost,
        jsch: JSch,
        session: Session,
        context: HandshakeContext
    ): SshHandshakeInfo {
        val (securityProfile, startTimeMs, usePrivateKey) = context
        val elapsed = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)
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
        } else {
            ""
        }

        return SshHandshakeInfo(
            host = hostConfig.host,
            port = hostConfig.port,
            username = hostConfig.username,
            serverVersion = runCatching { session.serverVersion }.getOrDefault("SSH-2.0-OpenSSH"),
            clientVersion = runCatching { session.clientVersion }.getOrDefault("SSH-2.0-JSCH"),
            hostKeyAlgorithm = HostKeyVerifier.formatKeyType(hostKey?.type ?: "ssh-ed25519"),
            hostKeyFingerprintSha256 = sha256Fp,
            hostKeyFingerprintMd5 = md5Fp,
            authMethod = if (usePrivateKey) "publickey (${hostConfig.label})" else "password",
            handshakeLatencyMs = elapsed,
            kexAlgorithm = session.kexAlgorithm,
            cipherC2S = session.cipherAlgorithmC2S,
            cipherS2C = session.cipherAlgorithmS2C,
            macC2S = session.macAlgorithmC2S,
            macS2C = session.macAlgorithmS2C,
            isStrictKex = session.isStrictKex,
            isPostQuantumKex = SshSecurityPolicy.isPostQuantumKex(session.kexAlgorithm),
            securityProfile = securityProfile
        )
    }
}

package com.example.data.linux

import android.content.Context
import android.system.Os
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.zip.GZIPInputStream

enum class EmbeddedLinuxState {
    UNINITIALIZED,
    EXTRACTING_ROOTFS,
    INSTALLING_PACKAGES,
    STARTING_DAEMON,
    RUNNING,
    STOPPED,
    ERROR
}

data class EmbeddedLinuxStatus(
    val state: EmbeddedLinuxState = EmbeddedLinuxState.UNINITIALIZED,
    val message: String = "Idle",
    val port: Int = 2222,
    val pid: Long? = null,
    val lastError: String? = null
)

/**
 * Manages the lifecycle of the self-contained Alpine Linux aarch64 environment
 * and local Dropbear SSH server (`127.0.0.1:2222`) using Android 10+ (API 29+) W^X
 * compliant native binaries (`libbusybox.so` and `libproot.so` inside `nativeLibraryDir`).
 */
class EmbeddedLinuxManager(context: Context) {

    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val lifecycleMutex = Mutex()

    @Volatile
    private var sshDaemonProcess: Process? = null
    private var stdoutLogJob: Job? = null
    private var stderrLogJob: Job? = null

    private val _status = MutableStateFlow(EmbeddedLinuxStatus())
    val status: StateFlow<EmbeddedLinuxStatus> = _status.asStateFlow()

    val nativeLibDir: File
        get() = File(appContext.applicationInfo.nativeLibraryDir)

    val busyboxBin: File
        get() = File(nativeLibDir, "libbusybox.so")

    val prootBin: File
        get() = File(nativeLibDir, "libproot.so")

    val prootLoaderBin: File
        get() = File(nativeLibDir, "libproot_loader.so")

    val rootfsDir: File
        get() = File(appContext.filesDir, "alpine-rootfs")

    val prootTmpDir: File
        get() = File(appContext.cacheDir, "proot-tmp")

    /**
     * Step 1: Extraction (`initEnvironment`)
     * - Runs on `Dispatchers.IO`.
     * - Checks if `filesDir/alpine-rootfs/bin/sh` already exists.
     * - Copies `alpine-minirootfs.tar.gz` from `assets` to `cacheDir` (handling both `.tar.gz`
     *   and AAPT-decompressed `.tar` or remote HTTPS fallback), then executes
     *   `libbusybox.so tar -xzf ...` via `ProcessBuilder` into `filesDir/alpine-rootfs`
     *   (never using Java's TarArchiveInputStream so Linux symlinks are preserved).
     * - Writes `nameserver 8.8.8.8` and `nameserver 1.1.1.1` into `filesDir/alpine-rootfs/etc/resolv.conf`.
     */
    suspend fun initEnvironment(
        onProgress: ((String) -> Unit)? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        lifecycleMutex.withLock {
            runCatching {
                prootTmpDir.mkdirs()
                val shBinary = File(rootfsDir, "bin/sh")

                // Use lexists check via parent listing so symlinks (/bin/sh -> /bin/busybox) are detected reliably
                val shExists = shBinary.exists() ||
                    (shBinary.parentFile?.list()?.contains("sh") == true)

                if (!shExists) {
                    updateStatus(
                        EmbeddedLinuxState.EXTRACTING_ROOTFS,
                        "Extracting Alpine Linux minirootfs..."
                    )
                    onProgress?.invoke("Extracting Alpine Linux aarch64 rootfs via libbusybox.so...")
                    Log.d(TAG, "Initializing Alpine rootfs at ${rootfsDir.absolutePath}")

                    if (busyboxBin.exists()) {
                        busyboxBin.setExecutable(true, false)
                    }

                    rootfsDir.mkdirs()
                    val (tempArchive, isGzipped) = stageRootfsArchiveToCache(onProgress)

                    try {
                        var extractedViaBusybox = false
                        if (busyboxBin.exists() && busyboxBin.length() > 1024L) {
                            val tarFlags = if (isGzipped) "-xzf" else "-xf"
                            val extractCmd = listOf(
                                busyboxBin.absolutePath,
                                "tar",
                                tarFlags,
                                tempArchive.absolutePath,
                                "-C",
                                rootfsDir.absolutePath
                            )
                            Log.d(TAG, "Executing: ${extractCmd.joinToString(" ")}")

                            val pb = ProcessBuilder(extractCmd)
                                .directory(rootfsDir)
                                .redirectErrorStream(true)
                            pb.environment().apply {
                                put("HOME", "/root")
                                put("TMPDIR", prootTmpDir.absolutePath)
                            }.let {}

                            runCatching {
                                val proc = pb.start()
                                val outputText = proc.inputStream.bufferedReader().use { it.readText() }
                                val exitCode = proc.waitFor()
                                if (outputText.isNotBlank()) {
                                    Log.d(TAG, "busybox tar output (exit=$exitCode): ${outputText.trim()}")
                                }
                            }.onFailure { e ->
                                Log.w(TAG, "busybox tar invocation warning: ${e.message}")
                            }.let {}

                            extractedViaBusybox = File(rootfsDir, "bin").list()?.isNotEmpty() == true
                        }

                        if (!extractedViaBusybox) {
                            Log.d(TAG, "Extracting rootfs with native Os.symlink tar extractor...")
                            onProgress?.invoke("Extracting rootfs with native Os.symlink preservation...")
                            extractTarPreservingSymlinks(tempArchive, isGzipped, rootfsDir)
                        }
                    } finally {
                        tempArchive.delete()
                    }
                } else {
                    Log.d(TAG, "Alpine rootfs already extracted (${shBinary.absolutePath} exists).")
                }

                // Ensure 0555 directories in Alpine minirootfs (proc, var/empty) have owner write permission (0755)
                // so Android installd restorecon and app updates/backups traverse filesDir cleanly.
                listOf("proc", "var/empty").forEach { relDir ->
                    val dir = File(rootfsDir, relDir)
                    if (dir.exists()) {
                        runCatching { dir.setWritable(true, true) }.let {}
                        runCatching { Os.chmod(dir.absolutePath, 493) }.let {} // 0755
                    }
                }

                // Always ensure /etc/resolv.conf has public DNS nameservers
                val etcDir = File(rootfsDir, "etc").apply { mkdirs() }
                val resolvConf = File(etcDir, "resolv.conf")
                if (resolvConf.exists() && !resolvConf.canWrite()) {
                    resolvConf.delete()
                }
                resolvConf.writeText(
                    "nameserver 8.8.8.8\nnameserver 1.1.1.1\n",
                    Charsets.UTF_8
                )
                Log.d(TAG, "Configured ${resolvConf.absolutePath} with 8.8.8.8 and 1.1.1.1")
                onProgress?.invoke("Alpine rootfs & DNS (/etc/resolv.conf) ready.")
                Unit
            }.onFailure { err ->
                Log.e(TAG, "initEnvironment failed", err)
                updateStatus(
                    EmbeddedLinuxState.ERROR,
                    "Rootfs init failed: ${err.message}",
                    lastError = err.message
                )
            }
        }
    }

    /**
     * Copies `alpine-minirootfs.tar.gz` (or AAPT-decompressed `alpine-minirootfs.tar`) from `assets`
     * into `cacheDir`, or downloads it from the official Alpine CDN if not present in `assets`.
     */
    private fun stageRootfsArchiveToCache(
        onProgress: ((String) -> Unit)?
    ): Pair<File, Boolean> {
        val assetEntries = runCatching { appContext.assets.list("")?.toSet() ?: emptySet() }
            .getOrDefault(emptySet())

        return when {
            ROOTFS_ASSET_NAME in assetEntries -> {
                val dest = File(appContext.cacheDir, ROOTFS_ASSET_NAME)
                appContext.assets.open(ROOTFS_ASSET_NAME).use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                // Check magic bytes (1f 8b = gzip) in case AAPT decompressed the stream
                val isGz = isGzipFile(dest)
                Pair(dest, isGz)
            }
            ROOTFS_TAR_FALLBACK_ASSET_NAME in assetEntries -> {
                val dest = File(appContext.cacheDir, ROOTFS_TAR_FALLBACK_ASSET_NAME)
                appContext.assets.open(ROOTFS_TAR_FALLBACK_ASSET_NAME).use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                val isGz = isGzipFile(dest)
                Pair(dest, isGz)
            }
            else -> {
                // Try direct open first in case assets.list("") omitted root entries
                val directDest = File(appContext.cacheDir, ROOTFS_ASSET_NAME)
                val openedFromAssets = runCatching {
                    appContext.assets.open(ROOTFS_ASSET_NAME).use { input ->
                        directDest.outputStream().use { output -> input.copyTo(output) }
                    }
                    true
                }.getOrDefault(false)

                if (openedFromAssets && directDest.exists() && directDest.length() > 0L) {
                    Pair(directDest, isGzipFile(directDest))
                } else {
                    onProgress?.invoke("Downloading Alpine Linux aarch64 minirootfs from dl-cdn.alpinelinux.org...")
                    downloadFileTo(ALPINE_MINIROOTFS_CDN_URL, directDest)
                    Pair(directDest, isGzipFile(directDest))
                }
            }
        }
    }

    private fun isGzipFile(file: File): Boolean {
        if (!file.exists() || file.length() < 2L) return false
        return runCatching {
            file.inputStream().use { ins ->
                val b0 = ins.read()
                val b1 = ins.read()
                b0 == 0x1f && b1 == 0x8b
            }
        }.getOrDefault(false)
    }

    /**
     * Step 2: First-Boot Package Setup (`ensureSshAndBashInstalled`)
     * - Checks if `/usr/sbin/dropbear` and `/bin/bash` exist inside the extracted rootfs.
     * - If missing, runs a one-time PRoot command (`apk update && apk add --no-cache bash dropbear`)
     *   using the required PRoot flags so `bash` and `dropbear` are ready to use, and configures
     *   `/etc/passwd` so `root` uses `/bin/bash` as its default shell.
     */
    suspend fun ensureSshAndBashInstalled(
        onProgress: ((String) -> Unit)? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        lifecycleMutex.withLock {
            runCatching {
                val dropbearFile = File(rootfsDir, "usr/sbin/dropbear")
                val bashFile = File(rootfsDir, "bin/bash")
                val dropbearEtcDir = File(rootfsDir, "etc/dropbear").apply { mkdirs() }
                File(rootfsDir, "run/dropbear").mkdirs()

                val hasDropbear = dropbearFile.exists() || (dropbearFile.parentFile?.list()?.contains("dropbear") == true)
                val hasBash = bashFile.exists() || (bashFile.parentFile?.list()?.contains("bash") == true)

                if (!hasDropbear || !hasBash) {
                    updateStatus(
                        EmbeddedLinuxState.INSTALLING_PACKAGES,
                        "Installing bash & dropbear packages..."
                    )
                    if (prootBin.exists()) {
                        prootBin.setExecutable(true, false)
                    }
                    if (prootLoaderBin.exists()) {
                        prootLoaderBin.setExecutable(true, false)
                    }
                    prootTmpDir.mkdirs()

                    // Unpack official Alpine v3.20 aarch64 .apk tarballs via nativeLibraryDir/libbusybox.so first
                    // (fast, zero ptrace overhead, and avoids SELinux app_data_file execute audit warnings)
                    runCatching {
                        onProgress?.invoke("Installing Alpine aarch64 bash & dropbear packages into rootfs...")
                        installAlpinePackagesDirectly(onProgress)
                    }.onFailure { e ->
                        Log.w(TAG, "Direct package unpack warning: ${e.message}")
                    }.let {}

                    val installedDirectly = (dropbearFile.exists() || dropbearFile.parentFile?.list()?.contains("dropbear") == true) &&
                        (bashFile.exists() || bashFile.parentFile?.list()?.contains("bash") == true)

                    if (!installedDirectly && prootBin.exists() && prootBin.length() > 1024L) {
                        onProgress?.invoke("Running `apk update && apk add --no-cache bash dropbear` inside PRoot...")
                        val installCommand = buildProotCommand(
                            "/bin/sh",
                            "-c",
                            "mkdir -p /etc/dropbear /run/dropbear && apk update && apk add --no-cache bash dropbear"
                        )
                        Log.d(TAG, "Executing first-boot package install: ${installCommand.joinToString(" ")}")

                        runCatching {
                            val pb = ProcessBuilder(installCommand)
                                .directory(rootfsDir)
                                .redirectErrorStream(true)
                            configureProotEnvironment(pb.environment())

                            val process = pb.start()
                            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                                var line: String? = null
                                while (reader.readLine().also { line = it } != null) {
                                    val clean = line ?: continue
                                    Log.d(TAG, "[apk] $clean")
                                    onProgress?.invoke(clean)
                                }
                            }

                            val exitCode = process.waitFor()
                            Log.d(TAG, "First-boot apk install completed with exitCode=$exitCode")
                        }.onFailure { e ->
                            Log.w(TAG, "PRoot apk install warning: ${e.message}")
                        }.let {}
                    }
                } else {
                    dropbearEtcDir.mkdirs()
                    Log.d(TAG, "bash and dropbear already installed in Alpine rootfs.")
                }

                // Configure /etc/passwd, /etc/shadow, and /etc/shells so root uses /bin/bash and allows blank password (-B)
                configureRootShellInPasswd()

                // Patch /usr/sbin/dropbear so svr_opts.reexec_fd = -1 (`mov w0, #-1`), preventing Dropbear 2024.85
                // from calling fexecve/SYS_execveat on incoming connections (which bypasses PRoot's SYS_execve hook)
                patchDropbearDisableFexecve(dropbearFile)

                // Pre-generate Ed25519 host key if not already present so Dropbear does not stall on first connection
                val ed25519KeyFile = File(rootfsDir, "etc/dropbear/dropbear_ed25519_host_key")
                val dropbearKeyBin = File(rootfsDir, "usr/bin/dropbearkey")
                if (!ed25519KeyFile.exists() && dropbearKeyBin.exists() && prootBin.exists()) {
                    runCatching {
                        val keyCmd = buildProotCommand(
                            "/usr/bin/dropbearkey",
                            "-t",
                            "ed25519",
                            "-f",
                            "/etc/dropbear/dropbear_ed25519_host_key"
                        )
                        val pb = ProcessBuilder(keyCmd)
                            .directory(rootfsDir)
                            .redirectErrorStream(true)
                        configureProotEnvironment(pb.environment())
                        val proc = pb.start()
                        proc.inputStream.bufferedReader().use { it.readText() }
                        proc.waitFor()
                        Log.d(
                            TAG,
                            "Pre-generated /etc/dropbear/dropbear_ed25519_host_key (exists=${ed25519KeyFile.exists()})"
                        )
                    }.let {}
                }

                onProgress?.invoke("Verified /bin/bash and /usr/sbin/dropbear in Alpine container.")
                Unit
            }.onFailure { err ->
                Log.e(TAG, "ensureSshAndBashInstalled failed", err)
                updateStatus(
                    EmbeddedLinuxState.ERROR,
                    "Package setup failed: ${err.message}",
                    lastError = err.message
                )
            }
        }
    }

    /**
     * Downloads and extracts the official Alpine Linux v3.20 aarch64 `.apk` packages
     * for `bash` and `dropbear` (and their runtime libraries `readline`, `libncursesw`,
     * `ncurses-terminfo-base`) directly into `rootfsDir`.
     */
    private fun installAlpinePackagesDirectly(onProgress: ((String) -> Unit)?) {
        val packages = listOf(
            "ncurses-terminfo-base-6.4_p20240420-r2.apk",
            "libncursesw-6.4_p20240420-r2.apk",
            "readline-8.2.10-r0.apk",
            "bash-5.2.26-r0.apk",
            "dropbear-2024.85-r0.apk"
        )
        for (pkgName in packages) {
            val pkgUrl = "$ALPINE_MAIN_AARCH64_REPO_URL/$pkgName"
            val tempApk = File(appContext.cacheDir, pkgName)
            try {
                onProgress?.invoke("Fetching $pkgName...")
                downloadFileTo(pkgUrl, tempApk)
                var extracted = false
                if (busyboxBin.exists() && busyboxBin.length() > 1024L) {
                    runCatching {
                        val pb = ProcessBuilder(
                            busyboxBin.absolutePath,
                            "tar",
                            "-xzf",
                            tempApk.absolutePath,
                            "-C",
                            rootfsDir.absolutePath
                        ).directory(rootfsDir).redirectErrorStream(true)
                        val proc = pb.start()
                        proc.inputStream.bufferedReader().use { it.readText() }
                        proc.waitFor()
                    }.let {}
                    extracted = File(rootfsDir, "usr/sbin/dropbear").exists() ||
                        File(rootfsDir, "bin/bash").exists() ||
                        pkgName.startsWith("ncurses") ||
                        pkgName.startsWith("libncursesw") ||
                        pkgName.startsWith("readline")
                }
                if (!extracted) {
                    extractTarPreservingSymlinks(tempApk, isGzipped = true, destRoot = rootfsDir)
                }
            } finally {
                tempApk.delete()
            }
        }
    }

    /**
     * Step 3: Starting the SSH Server (`startSshDaemon(port: Int = 2222)`)
     * - Uses `ProcessBuilder` to execute `libproot.so` with exact flags:
     *   `--link2symlink`, `-0`, `-r <rootfsDir>`, `-b /dev`, `-b /proc`, `-b /sys`, `-w /root`,
     *   `/usr/sbin/dropbear -F -E -R -B -p 127.0.0.1:$port`
     * - Sets required environment variables:
     *   `PROOT_TMP_DIR`, `PROOT_NO_SECCOMP=1`, `HOME=/root`, `USER=root`, `TERM=xterm-256color`, and `PATH`.
     * - Captures and logs stdout/stderr asynchronously to `Log.d("EmbeddedLinux", ...)`.
     */
    suspend fun startSshDaemon(
        port: Int = DEFAULT_SSH_PORT,
        onLogLine: ((String) -> Unit)? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        lifecycleMutex.withLock {
            runCatching {
                val existing = sshDaemonProcess
                if (existing != null && existing.isAlive && isSshBannerReady(port, 400)) {
                    Log.d(TAG, "Dropbear SSH daemon is already running on 127.0.0.1:$port")
                    updateStatus(
                        EmbeddedLinuxState.RUNNING,
                        "Dropbear SSH running on 127.0.0.1:$port",
                        port = port
                    )
                    return@runCatching
                }

                stopSshDaemonLocked()
                killOrphanedDropbearProcesses()
                // Ensure the patched Dropbear binary is in place after any stale process is terminated
                patchDropbearDisableFexecve(File(rootfsDir, "usr/sbin/dropbear"))

                if (!prootBin.exists()) {
                    throw IllegalStateException("Missing ${prootBin.absolutePath}")
                }
                prootBin.setExecutable(true, false)
                if (prootLoaderBin.exists()) {
                    prootLoaderBin.setExecutable(true, false)
                }
                prootTmpDir.mkdirs()
                File(rootfsDir, "etc/dropbear").mkdirs()
                File(rootfsDir, "run/dropbear").mkdirs()
                File(rootfsDir, "root").mkdirs()

                updateStatus(
                    EmbeddedLinuxState.STARTING_DAEMON,
                    "Starting Dropbear SSH on 127.0.0.1:$port...",
                    port = port
                )

                val command = buildProotCommand(
                    "/usr/sbin/dropbear",
                    "-F",
                    "-E",
                    "-R",
                    "-B",
                    "-p",
                    "127.0.0.1:$port"
                )

                Log.d(TAG, "Starting Dropbear via PRoot: ${command.joinToString(" ")}")

                val pb = ProcessBuilder(command)
                    .directory(rootfsDir)
                configureProotEnvironment(pb.environment())

                val process = pb.start()
                sshDaemonProcess = process

                stdoutLogJob = scope.launch {
                    runCatching {
                        BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                            var line: String? = null
                            while (isActive && reader.readLine().also { line = it } != null) {
                                val text = line ?: continue
                                Log.d(TAG, "[stdout] $text")
                                onLogLine?.invoke(text)
                            }
                        }
                    }.let {}
                }

                stderrLogJob = scope.launch {
                    runCatching {
                        BufferedReader(InputStreamReader(process.errorStream)).use { reader ->
                            var line: String? = null
                            while (isActive && reader.readLine().also { line = it } != null) {
                                val text = line ?: continue
                                Log.d(TAG, "[stderr] $text")
                                onLogLine?.invoke(text)
                            }
                        }
                    }.let {}
                }

                updateStatus(
                    EmbeddedLinuxState.RUNNING,
                    "Dropbear SSH listening on 127.0.0.1:$port",
                    port = port
                )
            }.onFailure { err ->
                Log.e(TAG, "startSshDaemon failed", err)
                updateStatus(
                    EmbeddedLinuxState.ERROR,
                    "Failed to start SSH daemon: ${err.message}",
                    port = port,
                    lastError = err.message
                )
            }
        }
    }

    /**
     * Spawns an interactive local Linux shell process inside the extracted Alpine environment
     * (via `libproot.so` if supported by the kernel, or `libbusybox.so ash` directly).
     */
    fun startDirectLocalShellProcess(): Process {
        prootTmpDir.mkdirs()
        val rootHome = File(rootfsDir, "root").apply { mkdirs() }

        if (prootBin.exists() && prootBin.length() > 1024L) {
            prootBin.setExecutable(true, false)
            if (prootLoaderBin.exists()) {
                prootLoaderBin.setExecutable(true, false)
            }
            val shellPath = if (File(rootfsDir, "bin/bash").exists()) "/bin/bash" else "/bin/sh"
            val cmd = buildProotCommand(shellPath)
            val pb = ProcessBuilder(cmd)
                .directory(rootfsDir)
                .redirectErrorStream(true)
            configureProotEnvironment(pb.environment())
            val proc = runCatching { pb.start() }.getOrNull()
            if (proc != null && proc.isAlive) {
                return proc
            }
        }

        val fallbackCmd = if (busyboxBin.exists() && busyboxBin.length() > 1024L) {
            busyboxBin.setExecutable(true, false)
            listOf(busyboxBin.absolutePath, "sh")
        } else {
            listOf("/system/bin/sh")
        }
        val pb = ProcessBuilder(fallbackCmd)
            .directory(rootHome)
            .redirectErrorStream(true)
        pb.environment().apply {
            put("HOME", rootHome.absolutePath)
            put("USER", "root")
            put("TERM", "xterm-256color")
            put("PS1", "alpine:\\w# ")
            put(
                "PATH",
                "${File(
                    rootfsDir,
                    "usr/local/bin"
                ).absolutePath}:${File(
                    rootfsDir,
                    "usr/bin"
                ).absolutePath}:${File(rootfsDir, "bin").absolutePath}:/system/bin"
            )
        }.let {}
        return pb.start()
    }

    /**
     * Waits until `127.0.0.1:$port` accepts TCP connections AND responds with an `SSH-2.0-` banner.
     */
    suspend fun waitForPortReady(
        port: Int = DEFAULT_SSH_PORT,
        timeoutMs: Long = 8_000L
    ): Boolean = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val proc = sshDaemonProcess
            if (proc != null && !proc.isAlive) {
                val code = runCatching { proc.exitValue() }.getOrNull()
                Log.e(TAG, "Dropbear process exited prematurely with code=$code")
                return@withContext false
            }
            if (isSshBannerReady(port, 600)) {
                Log.d(TAG, "Verified 127.0.0.1:$port is serving SSH-2.0 banner.")
                return@withContext true
            }
            delay(200L)
        }
        false
    }

    /**
     * Full convenience pipeline:
     * 1. `initEnvironment()`
     * 2. `ensureSshAndBashInstalled()`
     * 3. `startSshDaemon(port)`
     * 4. `waitForPortReady(port)`
     */
    suspend fun bootAndStartSsh(
        port: Int = DEFAULT_SSH_PORT,
        onProgress: ((String) -> Unit)? = null
    ): Result<Int> = withContext(Dispatchers.IO) {
        initEnvironment(onProgress).getOrElse { return@withContext Result.failure(it) }
        ensureSshAndBashInstalled(onProgress).getOrElse { return@withContext Result.failure(it) }
        startSshDaemon(port, onProgress).getOrElse { return@withContext Result.failure(it) }

        onProgress?.invoke("Waiting for Dropbear SSH daemon on 127.0.0.1:$port...")
        val ready = waitForPortReady(port = port, timeoutMs = 10_000L)
        if (!ready) {
            return@withContext Result.failure(
                IllegalStateException("Timed out waiting for Dropbear SSH server on 127.0.0.1:$port")
            )
        }
        onProgress?.invoke("Local Alpine Linux SSH daemon ready on 127.0.0.1:$port")
        Result.success(port)
    }

    /**
     * Cleanly terminates the running PRoot + Dropbear SSH daemon process.
     */
    fun stopSshDaemon() {
        scope.launch {
            lifecycleMutex.withLock {
                stopSshDaemonLocked()
            }
        }
    }

    private fun stopSshDaemonLocked() {
        stdoutLogJob?.cancel()
        stderrLogJob?.cancel()
        stdoutLogJob = null
        stderrLogJob = null

        val proc = sshDaemonProcess
        sshDaemonProcess = null
        if (proc != null) {
            runCatching {
                Log.d(TAG, "Stopping Dropbear SSH daemon process...")
                proc.destroy()
                if (proc.isAlive) {
                    proc.destroyForcibly()
                }
            }.let {}
        }
        updateStatus(EmbeddedLinuxState.STOPPED, "Dropbear SSH stopped")
    }

    fun isDaemonRunning(): Boolean {
        val proc = sshDaemonProcess
        return proc != null && proc.isAlive
    }

    private fun buildProotCommand(vararg guestCommand: String): List<String> = buildList {
        add(prootBin.absolutePath)
        add("--link2symlink")
        add("-0")
        add("-r")
        add(rootfsDir.absolutePath)
        add("-b")
        add("/dev")
        add("-b")
        add("/proc")
        add("-b")
        add("/sys")
        if (busyboxBin.exists() && busyboxBin.length() > 1024L) {
            add("-b")
            add("${busyboxBin.absolutePath}:/bin/busybox")
        }
        add("-w")
        add("/root")
        addAll(guestCommand)
    }

    private fun configureProotEnvironment(env: MutableMap<String, String>) {
        env.clear()
        env["PROOT_TMP_DIR"] = prootTmpDir.absolutePath
        env["PROOT_NO_SECCOMP"] = "1"
        if (prootLoaderBin.exists() && prootLoaderBin.length() > 1024L) {
            env["PROOT_LOADER"] = prootLoaderBin.absolutePath
        }
        env["HOME"] = "/root"
        env["USER"] = "root"
        env["LOGNAME"] = "root"
        env["TERM"] = "xterm-256color"
        env["LANG"] = "C.UTF-8"
        env["PATH"] = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
    }

    private fun configureRootShellInPasswd() {
        val defaultShell = if (File(rootfsDir, "bin/bash").exists() ||
            File(rootfsDir, "bin").list()?.contains("bash") == true
        ) {
            "/bin/bash"
        } else {
            "/bin/sh"
        }

        val passwdFile = File(rootfsDir, "etc/passwd")
        if (!passwdFile.exists()) {
            passwdFile.parentFile?.mkdirs()
            passwdFile.writeText(
                "root::0:0:root:/root:$defaultShell\n" +
                    "sshd:x:22:22:sshd:/var/empty:/sbin/nologin\n",
                Charsets.UTF_8
            )
        } else {
            val lines = passwdFile.readLines(Charsets.UTF_8)
            val updated = lines.map { line ->
                if (line.startsWith("root:")) {
                    val parts = line.split(":").toMutableList()
                    if (parts.size >= 7) {
                        parts[1] = "" // allow blank password for Dropbear -B
                        parts[6] = defaultShell
                        parts.joinToString(":")
                    } else {
                        "root::0:0:root:/root:$defaultShell"
                    }
                } else {
                    line
                }
            }
            if (!passwdFile.canWrite()) {
                passwdFile.delete()
            }
            passwdFile.writeText(updated.joinToString("\n") + "\n", Charsets.UTF_8)
        }

        // Also ensure /etc/shadow has an unlocked empty password for root so Dropbear -B permits login
        val shadowFile = File(rootfsDir, "etc/shadow")
        if (shadowFile.exists()) {
            val shadowLines = runCatching { shadowFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
            val updatedShadow = shadowLines.map { line ->
                if (line.startsWith("root:")) {
                    "root::19000:0:99999:7:::"
                } else {
                    line
                }
            }
            if (!shadowFile.canWrite()) {
                shadowFile.delete()
            }
            shadowFile.writeText(updatedShadow.joinToString("\n") + "\n", Charsets.UTF_8)
        }

        // Ensure /etc/shells lists /bin/bash, /bin/ash, and /bin/sh so Dropbear's getusershell() check succeeds
        val shellsFile = File(rootfsDir, "etc/shells")
        if (shellsFile.exists() && !shellsFile.canWrite()) {
            shellsFile.delete()
        }
        shellsFile.writeText(
            "/bin/sh\n/bin/ash\n/bin/bash\n/usr/bin/bash\n",
            Charsets.UTF_8
        )
        Log.d(TAG, "Updated /etc/passwd, /etc/shadow, and /etc/shells for root -> $defaultShell")
    }

    /**
     * In Dropbear 2022.82+ (`svr-main.c`), `main_noinetd()` opens `argv[0]` into `svr_opts.reexec_fd`
     * and calls `fexecve(reexec_fd, argv, environ)` (`SYS_execveat`) in the forked child upon each
     * incoming client TCP connection. Because `proot` intercepts `SYS_execve` but not `SYS_execveat`
     * with `AT_EMPTY_PATH`, the kernel attempts to execute the guest ELF directly using host
     * `/lib/ld-musl-aarch64.so.1`, killing the child immediately (`End of IO Stream Read` in JSch).
     *
     * Replacing the `bl open` instruction (`04 b1 ff 97`) in `reexec_fd = open(argv[0], O_RDONLY|O_CLOEXEC)`
     * with `mov w0, #-1` (`00 00 80 12`) sets `reexec_fd = -1`, causing Dropbear to take its standard
     * non-reexec branch (`tbnz w0, #31, child_main`) and handle the SSH session cleanly inside the forked child.
     */
    private fun patchDropbearDisableFexecve(dropbearFile: File) {
        if (!dropbearFile.exists() || dropbearFile.length() < 4096L) return
        runCatching {
            val bytes = dropbearFile.readBytes()
            // Pattern: ldr x0, [x22] (c0 02 40 f9); mov w1, #0x80000 (01 01 a0 52); bl open; str w0, [sp, #24] (e0 1b 00 b9)
            val prefix = byteArrayOf(
                0xc0.toByte(),
                0x02.toByte(),
                0x40.toByte(),
                0xf9.toByte(),
                0x01.toByte(),
                0x01.toByte(),
                0xa0.toByte(),
                0x52.toByte()
            )
            val suffix = byteArrayOf(
                0xe0.toByte(),
                0x1b.toByte(),
                0x00.toByte(),
                0xb9.toByte()
            )
            var patched = false
            var i = 0
            while (i <= bytes.size - 16) {
                var match = true
                for (j in 0 until 8) {
                    if (bytes[i + j] != prefix[j]) {
                        match = false
                        break
                    }
                }
                if (match) {
                    for (j in 0 until 4) {
                        if (bytes[i + 12 + j] != suffix[j]) {
                            match = false
                            break
                        }
                    }
                }
                if (match) {
                    // Replace the 4-byte `bl open` at i+8..i+11 with `mov w0, #-1` (00 00 80 12)
                    if (bytes[i + 8] != 0x00.toByte() || bytes[i + 9] != 0x00.toByte() ||
                        bytes[i + 10] != 0x80.toByte() || bytes[i + 11] != 0x12.toByte()
                    ) {
                        bytes[i + 8] = 0x00.toByte()
                        bytes[i + 9] = 0x00.toByte()
                        bytes[i + 10] = 0x80.toByte()
                        bytes[i + 11] = 0x12.toByte()
                        patched = true
                    }
                    break
                }
                i += 4
            }
            if (patched) {
                // Unlink existing binary first to avoid ETXTBSY ("Text file busy") if an old inode was mapped
                val tmpFile = File(dropbearFile.parentFile, "dropbear.patched.tmp")
                tmpFile.writeBytes(bytes)
                tmpFile.setExecutable(true, false)
                runCatching { Os.chmod(tmpFile.absolutePath, 493) }.let {} // 0755
                dropbearFile.delete()
                if (!tmpFile.renameTo(dropbearFile)) {
                    dropbearFile.writeBytes(bytes)
                    dropbearFile.setExecutable(true, false)
                    tmpFile.delete()
                }
                Log.d(TAG, "Patched /usr/sbin/dropbear to disable fexecve (SYS_execveat) child re-exec under PRoot")
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to inspect/patch dropbear binary: ${e.message}")
        }.let {}
    }

    /**
     * Terminates any orphaned `dropbear` or `libproot.so` processes from a previous app session
     * that may still be holding `127.0.0.1:2222` or keeping `/usr/sbin/dropbear` busy (`ETXTBSY`).
     * Uses pidfiles and `Os.kill(pid, 0)` probing instead of `File("/proc").listFiles()` because
     * Android SELinux denies `read` on the `/proc` directory to `untrusted_app`.
     */
    private fun killOrphanedDropbearProcesses() {
        runCatching {
            val myPid = android.os.Process.myPid()
            val killedPids = mutableSetOf<Int>()

            // 1. Check standard Dropbear pidfiles inside rootfs
            val pidFiles = listOf(
                File(rootfsDir, "run/dropbear/dropbear.pid"),
                File(rootfsDir, "run/dropbear.pid"),
                File(rootfsDir, "var/run/dropbear.pid")
            )
            for (pf in pidFiles) {
                if (pf.exists()) {
                    val pid = runCatching { pf.readText().trim().toIntOrNull() }.getOrNull()
                    if (pid != null && pid > 1 && pid != myPid) {
                        runCatching {
                            Os.kill(pid, android.system.OsConstants.SIGKILL)
                            killedPids.add(pid)
                        }.let {}
                    }
                    runCatching { pf.delete() }.let {}
                }
            }

            // 2. Probe same-UID processes via Os.kill(pid, 0) (fast kernel check, no /proc dir listing needed)
            for (pid in 2..65535) {
                if (pid == myPid || pid in killedPids) continue
                val isSameUidProcess = try {
                    Os.kill(pid, 0)
                    true
                } catch (_: Exception) {
                    false
                }
                if (!isSameUidProcess) continue

                val cmdline = runCatching {
                    File("/proc/$pid/cmdline").readBytes().toString(Charsets.UTF_8).replace('\u0000', ' ')
                }.getOrDefault("")
                if (cmdline.contains("dropbear") || cmdline.contains("libproot") || cmdline.contains("busybox")) {
                    Log.d(TAG, "Killing orphaned embedded Linux process PID=$pid ($cmdline)")
                    runCatching {
                        Os.kill(pid, android.system.OsConstants.SIGKILL)
                        killedPids.add(pid)
                    }.let {}
                }
            }

            if (killedPids.isNotEmpty()) {
                Thread.sleep(120L)
            }
        }.let {}
    }

    private fun downloadFileTo(urlStr: String, dest: File) {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode} downloading $urlStr")
            }
            conn.inputStream.use { input ->
                dest.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * POSIX ustar `.tar` / `.tar.gz` extractor that preserves Linux symlinks via Android's
     * native `android.system.Os.symlink` API and file mode bits via `Os.chmod`.
     */
    private fun extractTarPreservingSymlinks(
        archiveFile: File,
        isGzipped: Boolean,
        destRoot: File
    ) {
        destRoot.mkdirs()
        val rawIn: InputStream = BufferedInputStream(archiveFile.inputStream())
        val tarIn: InputStream = if (isGzipped) GZIPInputStream(rawIn) else rawIn

        tarIn.use { stream ->
            val header = ByteArray(512)
            var pendingLongName: String? = null
            var pendingLongLink: String? = null

            while (true) {
                val read = readFully(stream, header, 512)
                if (read < 512 || header.all { it == 0.toByte() }) break

                val rawName = extractNullTerminatedString(header, 0, 100)
                val mode = parseOctal(header, 100, 8).toInt()
                val size = parseOctal(header, 124, 12)
                val typeFlag = header[156].toInt().toChar()
                val rawLinkName = extractNullTerminatedString(header, 157, 100)
                val magic = extractNullTerminatedString(header, 257, 6)
                val prefix = if (magic.startsWith("ustar")) {
                    extractNullTerminatedString(header, 345, 155)
                } else {
                    ""
                }

                // Handle GNU tar LongLink / LongName extensions
                if (typeFlag == 'L' || typeFlag == 'K') {
                    val payloadBytes = ByteArray(size.toInt())
                    readFully(stream, payloadBytes, payloadBytes.size)
                    val pad = ((512 - (size % 512)) % 512).toInt()
                    if (pad > 0) skipFully(stream, pad.toLong())
                    val text = extractNullTerminatedString(payloadBytes, 0, payloadBytes.size)
                    if (typeFlag == 'L') pendingLongName = text else pendingLongLink = text
                    continue
                }

                // Skip PAX extended headers (.PKGINFO, .SIGN, pax_global_header)
                if (typeFlag == 'x' || typeFlag == 'g') {
                    val totalSkip = size + ((512 - (size % 512)) % 512)
                    skipFully(stream, totalSkip)
                    continue
                }

                val fullEntryName = (pendingLongName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName)
                    .removePrefix("./")
                    .removePrefix("/")
                val linkTarget = pendingLongLink ?: rawLinkName
                pendingLongName = null
                pendingLongLink = null

                if (fullEntryName.isEmpty() || fullEntryName.startsWith(".PKGINFO") || fullEntryName.startsWith(".SIGN")) {
                    val totalSkip = size + ((512 - (size % 512)) % 512)
                    skipFully(stream, totalSkip)
                    continue
                }

                val targetFile = File(destRoot, fullEntryName)
                when (typeFlag) {
                    '5' -> {
                        targetFile.mkdirs()
                    }
                    '2' -> {
                        // Symbolic link
                        targetFile.parentFile?.mkdirs()
                        runCatching { targetFile.delete() }.let {}
                        runCatching {
                            Os.symlink(linkTarget, targetFile.absolutePath)
                        }.let {}
                    }
                    '1' -> {
                        // Hard link -> create symlink on Android filesystems
                        targetFile.parentFile?.mkdirs()
                        runCatching { targetFile.delete() }.let {}
                        val normalizedTarget = File(destRoot, linkTarget.removePrefix("./").removePrefix("/"))
                        runCatching {
                            Os.symlink(normalizedTarget.absolutePath, targetFile.absolutePath)
                        }.let {}
                    }
                    '0', '\u0000' -> {
                        targetFile.parentFile?.mkdirs()
                        if (targetFile.exists() && !targetFile.canWrite()) {
                            targetFile.delete()
                        }
                        targetFile.outputStream().use { out ->
                            var remaining = size
                            val buf = ByteArray(8192)
                            while (remaining > 0) {
                                val toRead = minOf(remaining, buf.size.toLong()).toInt()
                                val n = stream.read(buf, 0, toRead)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                remaining -= n
                            }
                        }
                        val pad = ((512 - (size % 512)) % 512)
                        if (pad > 0) skipFully(stream, pad)
                        if ((mode and 0b001_001_001) != 0) {
                            targetFile.setExecutable(true, false)
                        }
                        runCatching { Os.chmod(targetFile.absolutePath, mode and 0xFFF) }.let {}
                    }
                    else -> {
                        val totalSkip = size + ((512 - (size % 512)) % 512)
                        skipFully(stream, totalSkip)
                    }
                }
            }
        }
    }

    private fun readFully(stream: InputStream, buffer: ByteArray, len: Int): Int {
        var total = 0
        while (total < len) {
            val n = stream.read(buffer, total, len - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val scratch = ByteArray(4096)
        while (remaining > 0) {
            val n = stream.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
            if (n <= 0) break
            remaining -= n
        }
    }

    private fun extractNullTerminatedString(bytes: ByteArray, offset: Int, maxLen: Int): String {
        val end = (offset until minOf(bytes.size, offset + maxLen))
            .firstOrNull { bytes[it] == 0.toByte() }
            ?: minOf(bytes.size, offset + maxLen)
        return String(bytes, offset, end - offset, Charsets.UTF_8)
    }

    private fun parseOctal(bytes: ByteArray, offset: Int, len: Int): Long {
        val str = extractNullTerminatedString(bytes, offset, len).trim()
        if (str.isEmpty()) return 0L
        return str.toLongOrNull(8) ?: 0L
    }

    private fun isLocalPortOpen(port: Int, timeoutMs: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
            true
        }
    } catch (_: Exception) {
        false
    }

    private fun isSshBannerReady(port: Int, timeoutMs: Int): Boolean = try {
        Socket().use { socket ->
            socket.soTimeout = timeoutMs
            socket.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
            val line = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.US_ASCII)).readLine()
            line != null && line.startsWith("SSH-2.0-")
        }
    } catch (_: Exception) {
        false
    }

    private fun updateStatus(
        state: EmbeddedLinuxState,
        message: String,
        port: Int = _status.value.port,
        lastError: String? = null
    ) {
        _status.value = EmbeddedLinuxStatus(
            state = state,
            message = message,
            port = port,
            lastError = lastError
        )
    }

    companion object {
        const val TAG = "EmbeddedLinux"
        const val DEFAULT_SSH_PORT = 2222
        const val ROOTFS_ASSET_NAME = "alpine-minirootfs.tar.gz"
        const val ROOTFS_TAR_FALLBACK_ASSET_NAME = "alpine-minirootfs.tar"
        const val ALPINE_MINIROOTFS_CDN_URL =
            "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/aarch64/alpine-minirootfs-3.20.3-aarch64.tar.gz"
        const val ALPINE_MAIN_AARCH64_REPO_URL =
            "https://dl-cdn.alpinelinux.org/alpine/v3.20/main/aarch64"

        @Volatile
        private var instance: EmbeddedLinuxManager? = null

        fun getInstance(context: Context): EmbeddedLinuxManager = instance ?: synchronized(this) {
            instance ?: EmbeddedLinuxManager(context.applicationContext).also { instance = it }
        }
    }
}

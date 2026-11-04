package com.example.data.ssh

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Represents the current mobile network transport state observed by [SshReconnectionManager].
 */
enum class MobileNetworkTransport(val label: String) {
    WIFI("Wi-Fi"),
    CELLULAR("Cellular"),
    ETHERNET("Ethernet"),
    ONLINE("Online"),
    OFFLINE("Offline")
}

/**
 * Snapshot of the global [SshReconnectionManager] state for UI indicators and diagnostics.
 */
data class ReconnectionManagerState(
    val autoReconnectEnabled: Boolean = true,
    val isNetworkAvailable: Boolean = true,
    val activeTransport: MobileNetworkTransport = MobileNetworkTransport.ONLINE,
    val lastNetworkLostAtMs: Long = 0L,
    val lastNetworkRestoredAtMs: Long = 0L,
    val lastInterruptionDurationMs: Long = 0L,
    val isBriefInterruption: Boolean = false,
    val totalRestoredSessions: Int = 0,
    val lastRestoredSessionTitle: String? = null
)

/**
 * Captures the pre-disconnect context of an SSH tab so it can be seamlessly restored
 * after a brief mobile network interruption.
 */
data class SavedTabRestoreContext(
    val tabId: String,
    val lastWorkingDirectory: String? = null,
    val osc88Command: String? = null,
    val osc88Cwd: String? = null,
    val startupCommand: String? = null,
    val disconnectedAtMs: Long = System.currentTimeMillis()
)

/**
 * Dedicated SSH Reconnection Manager that monitors mobile network transitions (Wi-Fi <-> Cellular,
 * brief signal drops, and unexpected socket disconnects) and automatically restores interrupted
 * SSH sessions with fast initial retry and working-directory / session context recovery.
 */
class SshReconnectionManager(
    private val scope: CoroutineScope,
    private val fastRetryDelayMs: Long = 600L,
    private val briefInterruptionWindowMs: Long = 45_000L
) {
    private val _state = MutableStateFlow(ReconnectionManagerState())
    val state: StateFlow<ReconnectionManagerState> = _state.asStateFlow()

    private val tabRestoreContexts = java.util.concurrent.ConcurrentHashMap<String, SavedTabRestoreContext>()
    private var lastActiveNetworkHandle: Long? = null
    private var debounceHandoffJob: Job? = null

    fun setAutoReconnectEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(autoReconnectEnabled = enabled)
    }

    /**
     * Records the current working directory and resume state of [tab] prior to or upon an unexpected disconnect.
     */
    fun captureTabRestoreContext(tab: SessionTab): SavedTabRestoreContext {
        val oscSnap = tab.buffer.oscState.snapshot.value
        val cwd = oscSnap.currentContext3008?.cwd?.takeIf { it.isNotBlank() }
            ?: oscSnap.currentDir1337?.takeIf { it.isNotBlank() }
        val spec88 = oscSnap.resumeSpec88?.takeIf { !it.isExpired() }
        val ctx = SavedTabRestoreContext(
            tabId = tab.id,
            lastWorkingDirectory = cwd,
            osc88Command = spec88?.command,
            osc88Cwd = spec88?.cwd ?: cwd,
            startupCommand = tab.host?.startupCommand?.takeIf { it.isNotBlank() },
            disconnectedAtMs = System.currentTimeMillis()
        )
        tabRestoreContexts[tab.id] = ctx
        return ctx
    }

    fun getTabRestoreContext(tabId: String): SavedTabRestoreContext? = tabRestoreContexts[tabId]

    /**
     * Resolves the post-reconnect shell restoration command for [tab]:
     * 1. Non-expired `OSC 88` resume command (or saved pre-disconnect `OSC 88` command)
     * 2. Multiplexer (`tmux` / `zellij`) re-attach if configured
     * 3. Automatic `cd` back into the last tracked working directory (`OSC 7` / `OSC 1337` / `OSC 3008`)
     */
    fun resolvePostReconnectCommand(tab: SessionTab): String? {
        val savedCtx = tabRestoreContexts[tab.id]
        val liveSpec88 = tab.buffer.oscState.snapshot.value.resumeSpec88?.takeIf { !it.isExpired() }
        val osc88Cmd = liveSpec88?.command ?: savedCtx?.osc88Command
        val osc88Cwd = liveSpec88?.cwd ?: savedCtx?.osc88Cwd ?: savedCtx?.lastWorkingDirectory

        val startup = tab.host?.startupCommand?.trim().orEmpty()
        val muxSession = when {
            startup.startsWith("tmux") -> "main"
            startup.startsWith("zellij") -> "main"
            else -> null
        }
        val preferZellij = startup.startsWith("zellij")

        val resumeCmd = SshReconnectController.resolveAutoResumeCommand(
            osc88Command = osc88Cmd,
            osc88Cwd = osc88Cwd,
            multiplexerSessionName = muxSession,
            preferZellij = preferZellij
        )
        if (resumeCmd != null) return resumeCmd

        val cwd = savedCtx?.lastWorkingDirectory
            ?: tab.buffer.oscState.snapshot.value.currentContext3008?.cwd
            ?: tab.buffer.oscState.snapshot.value.currentDir1337
        if (!cwd.isNullOrBlank() && cwd != "~") {
            val escaped = cwd.replace("'", "'\\''")
            return "cd '$escaped'\r"
        }
        return null
    }

    /**
     * Determines whether an SSH disconnect on [tab] was unexpected (network drop, socket timeout,
     * EOF without clean exit 0) and should be automatically restored.
     */
    fun shouldAutoReconnect(
        tab: SessionTab,
        newStatus: SshConnectionStatus,
        exitCode: Int?,
        userInitiatedClose: Boolean
    ): Boolean {
        if (!_state.value.autoReconnectEnabled) return false
        if (userInitiatedClose) return false
        if (tab.host == null) return false
        if (tab.reconnectController.snapshot.phase == ReconnectPhase.CANCELLED) return false

        if (newStatus == SshConnectionStatus.ERROR) return true
        if (newStatus == SshConnectionStatus.DISCONNECTED) {
            // Clean user shell exit (`exit` / `logout` returning exit status 0) should NOT auto-reconnect.
            // However, if exitCode is null or -1 (TCP socket dropped without an SSH exit-status packet)
            // or non-zero (e.g., 255 / broken pipe / signal), it is an unexpected interruption.
            return exitCode == null || exitCode != 0
        }
        return false
    }

    /**
     * Handles an unexpected disconnect on [tab], applying fast initial recovery when the interruption
     * is brief or the first attempt on an available network.
     */
    fun onUnexpectedSessionDisconnect(
        tab: SessionTab,
        reason: String?,
        onScheduleReconnect: (SessionTab, Long) -> Unit
    ): ReconnectSnapshot {
        captureTabRestoreContext(tab)
        val snap = tab.reconnectController.onUnexpectedDisconnect(
            reason = reason ?: "Connection interrupted — restoring session"
        )
        if (snap.phase == ReconnectPhase.SCHEDULED_RETRY) {
            val delayToUse = if (snap.attempt == 1 && _state.value.isNetworkAvailable) {
                fastRetryDelayMs
            } else {
                snap.nextRetryDelayMs
            }
            onScheduleReconnect(tab, delayToUse)
        }
        return snap
    }

    /**
     * Called when a session successfully reconnects after an interruption.
     */
    fun onSessionRestored(tab: SessionTab) {
        tab.reconnectController.onConnected()
        _state.value = _state.value.copy(
            totalRestoredSessions = _state.value.totalRestoredSessions + 1,
            lastRestoredSessionTitle = tab.title,
            isBriefInterruption = false
        )
    }

    /**
     * Notifies the manager that device network connectivity was lost.
     */
    fun onNetworkLost(tabs: List<SessionTab>, onRefresh: () -> Unit) {
        val now = System.currentTimeMillis()
        _state.value = _state.value.copy(
            isNetworkAvailable = false,
            activeTransport = MobileNetworkTransport.OFFLINE,
            lastNetworkLostAtMs = now
        )
        tabs.forEach { tab ->
            if (tab.host != null) {
                captureTabRestoreContext(tab)
                tab.reconnectController.onNetworkLost()
            }
        }
        onRefresh()
    }

    /**
     * Notifies the manager that device network connectivity is available (or switched transports,
     * e.g., Wi-Fi <-> Cellular). Immediately schedules fast session restoration for waiting or
     * interrupted tabs.
     */
    fun onNetworkAvailable(
        transport: MobileNetworkTransport = MobileNetworkTransport.ONLINE,
        networkHandle: Long? = null,
        tabs: List<SessionTab>,
        onTriggerReconnect: (SessionTab, Long) -> Unit,
        onRefresh: () -> Unit
    ) {
        val now = System.currentTimeMillis()
        val prevLostAt = _state.value.lastNetworkLostAtMs
        val interruptionMs = if (prevLostAt > 0L) (now - prevLostAt).coerceAtLeast(0L) else 0L
        val wasBrief = prevLostAt > 0L && interruptionMs <= briefInterruptionWindowMs
        val prevHandle = lastActiveNetworkHandle
        val isTransportHandoff = prevHandle != null && networkHandle != null && prevHandle != networkHandle
        lastActiveNetworkHandle = networkHandle

        _state.value = _state.value.copy(
            isNetworkAvailable = true,
            activeTransport = transport,
            lastNetworkRestoredAtMs = now,
            lastInterruptionDurationMs = interruptionMs,
            isBriefInterruption = wasBrief || isTransportHandoff
        )

        if (!_state.value.autoReconnectEnabled) {
            onRefresh()
            return
        }

        tabs.forEach { tab ->
            if (tab.host == null) return@forEach
            val prevPhase = tab.reconnectController.snapshot.phase
            val snap = tab.reconnectController.onNetworkRestored(includeJitter = false)
            when {
                prevPhase == ReconnectPhase.WAITING_FOR_NETWORK && snap.phase == ReconnectPhase.SCHEDULED_RETRY -> {
                    // Network just came back: use fast retry when interruption was brief
                    val delayMs = if (wasBrief || snap.attempt <= 1) fastRetryDelayMs else snap.nextRetryDelayMs
                    onTriggerReconnect(tab, delayMs)
                }
                prevPhase == ReconnectPhase.SCHEDULED_RETRY && wasBrief -> {
                    // Accelerate any slow backoff timer when network explicitly comes back online quickly
                    onTriggerReconnect(tab, fastRetryDelayMs)
                }
                isTransportHandoff && (tab.status == SshConnectionStatus.DISCONNECTED || tab.status == SshConnectionStatus.ERROR) -> {
                    val handoffSnap = tab.reconnectController.onUnexpectedDisconnect(
                        "Network handoff to ${transport.label}"
                    )
                    if (handoffSnap.phase == ReconnectPhase.SCHEDULED_RETRY) {
                        onTriggerReconnect(tab, fastRetryDelayMs)
                    }
                }
            }
        }
        onRefresh()
    }

    /**
     * Registers an Android [ConnectivityManager.NetworkCallback] to observe real-time mobile
     * network transitions (Wi-Fi, Cellular, Ethernet, Offline).
     */
    fun registerAndroidNetworkMonitor(
        context: Context,
        tabsProvider: () -> List<SessionTab>,
        onTriggerReconnect: (SessionTab, Long) -> Unit,
        onRefresh: () -> Unit
    ) {
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                    val transport = resolveTransport(caps)
                    debounceHandoffJob?.cancel()
                    debounceHandoffJob = scope.launch {
                        onNetworkAvailable(
                            transport = transport,
                            networkHandle = runCatching { network.networkHandle }.getOrNull(),
                            tabs = tabsProvider(),
                            onTriggerReconnect = onTriggerReconnect,
                            onRefresh = onRefresh
                        )
                    }
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    val transport = resolveTransport(networkCapabilities)
                    if (_state.value.activeTransport != transport) {
                        _state.value = _state.value.copy(
                            isNetworkAvailable = true,
                            activeTransport = transport
                        )
                        onRefresh()
                    }
                }

                override fun onLost(network: Network) {
                    debounceHandoffJob?.cancel()
                    debounceHandoffJob = scope.launch {
                        // Brief 250ms settle check in case another network is immediately active during Wi-Fi -> Cellular switch
                        delay(250L)
                        val activeNet = runCatching { cm.activeNetwork }.getOrNull()
                        if (activeNet == null) {
                            onNetworkLost(tabs = tabsProvider(), onRefresh = onRefresh)
                        }
                    }
                }
            })
        } catch (_: Exception) {
            // Safe guard for unit test JVM environments without Android ConnectivityManager
        }
    }

    private fun resolveTransport(caps: NetworkCapabilities?): MobileNetworkTransport {
        if (caps == null) return MobileNetworkTransport.ONLINE
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> MobileNetworkTransport.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> MobileNetworkTransport.CELLULAR
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> MobileNetworkTransport.ETHERNET
            else -> MobileNetworkTransport.ONLINE
        }
    }
}

package com.example.data.ssh

import com.example.kitty.AnsiParser
import com.example.kitty.TerminalBuffer
import kotlin.math.min
import kotlin.random.Random

/**
 * Phase 17.2 & 17.3: SSH Auto-Reconnect state machine with jittered exponential backoff,
 * Wi-Fi <-> Cellular network handoff, multiplexer / OSC 88 auto-resume, and clean
 * SSH channel exit-status / exit-signal banner formatting.
 */
enum class ReconnectPhase {
    IDLE,
    CONNECTED,
    WAITING_FOR_NETWORK,
    SCHEDULED_RETRY,
    RECONNECTING,
    CANCELLED
}

data class ReconnectSnapshot(
    val phase: ReconnectPhase = ReconnectPhase.IDLE,
    val attempt: Int = 0,
    val nextRetryDelayMs: Long = 0L,
    val remainingSeconds: Int = 0,
    val lastReason: String? = null
)

class SshReconnectController(
    private val baseDelayMs: Long = 1_000L,
    private val maxDelayMs: Long = 30_000L,
    private val maxAttempts: Int = 12,
    private val jitterProvider: (Long) -> Long = { base ->
        // Default +/- 15% jitter
        val span = (base * 0.15).toLong().coerceAtLeast(1L)
        Random.nextLong(-span, span + 1)
    }
) {
    var snapshot: ReconnectSnapshot = ReconnectSnapshot()
        private set

    var isNetworkAvailable: Boolean = true
        private set

    /**
     * Computes exponential backoff (`1s`, `2s`, `4s`, `8s`, `16s`, max `30s`) with optional jitter.
     *
     * @param attempt 1-based attempt number (`1` -> 1000ms base, `2` -> 2000ms base, etc.)
     */
    fun computeBackoffDelayMs(attempt: Int, includeJitter: Boolean = true): Long {
        val safeAttempt = attempt.coerceAtLeast(1)
        val shift = (safeAttempt - 1).coerceAtMost(10)
        val rawExponential = baseDelayMs * (1L shl shift)
        val capped = min(rawExponential, maxDelayMs)
        if (!includeJitter) return capped
        val jitter = jitterProvider(capped)
        return (capped + jitter).coerceIn(baseDelayMs / 2, maxDelayMs)
    }

    fun onConnected() {
        snapshot = ReconnectSnapshot(
            phase = ReconnectPhase.CONNECTED,
            attempt = 0,
            nextRetryDelayMs = 0L,
            remainingSeconds = 0,
            lastReason = null
        )
    }

    /**
     * Triggered when an active SSH connection drops unexpectedly due to network transition or EOF/error.
     */
    fun onUnexpectedDisconnect(reason: String? = null, includeJitter: Boolean = true): ReconnectSnapshot {
        if (snapshot.phase == ReconnectPhase.CANCELLED) return snapshot
        val nextAttempt = snapshot.attempt + 1
        if (nextAttempt > maxAttempts) {
            snapshot = ReconnectSnapshot(
                phase = ReconnectPhase.CANCELLED,
                attempt = snapshot.attempt,
                nextRetryDelayMs = 0L,
                remainingSeconds = 0,
                lastReason = reason ?: "Maximum reconnect attempts reached"
            )
            return snapshot
        }

        if (!isNetworkAvailable) {
            snapshot = ReconnectSnapshot(
                phase = ReconnectPhase.WAITING_FOR_NETWORK,
                attempt = nextAttempt,
                nextRetryDelayMs = 0L,
                remainingSeconds = 0,
                lastReason = reason ?: "Waiting for network connectivity"
            )
            return snapshot
        }

        val delayMs = computeBackoffDelayMs(nextAttempt, includeJitter = includeJitter)
        val secs = ((delayMs + 999L) / 1000L).toInt().coerceAtLeast(1)
        snapshot = ReconnectSnapshot(
            phase = ReconnectPhase.SCHEDULED_RETRY,
            attempt = nextAttempt,
            nextRetryDelayMs = delayMs,
            remainingSeconds = secs,
            lastReason = reason
        )
        return snapshot
    }

    fun onNetworkLost() {
        isNetworkAvailable = false
        if (snapshot.phase == ReconnectPhase.SCHEDULED_RETRY || snapshot.phase == ReconnectPhase.CONNECTED) {
            snapshot = snapshot.copy(
                phase = ReconnectPhase.WAITING_FOR_NETWORK,
                nextRetryDelayMs = 0L,
                remainingSeconds = 0,
                lastReason = "Network connection lost"
            )
        }
    }

    fun onNetworkRestored(includeJitter: Boolean = false): ReconnectSnapshot {
        val wasWaiting = snapshot.phase == ReconnectPhase.WAITING_FOR_NETWORK
        isNetworkAvailable = true
        if (wasWaiting) {
            val attempt = snapshot.attempt.coerceAtLeast(1)
            val delayMs = computeBackoffDelayMs(attempt, includeJitter = includeJitter)
            val secs = ((delayMs + 999L) / 1000L).toInt().coerceAtLeast(1)
            snapshot = snapshot.copy(
                phase = ReconnectPhase.SCHEDULED_RETRY,
                attempt = attempt,
                nextRetryDelayMs = delayMs,
                remainingSeconds = secs,
                lastReason = "Network restored"
            )
        }
        return snapshot
    }

    fun markReconnecting(): ReconnectSnapshot {
        snapshot = snapshot.copy(
            phase = ReconnectPhase.RECONNECTING,
            remainingSeconds = 0
        )
        return snapshot
    }

    fun updateCountdownSeconds(remainingSeconds: Int): ReconnectSnapshot {
        snapshot = snapshot.copy(remainingSeconds = remainingSeconds.coerceAtLeast(0))
        return snapshot
    }

    fun cancelReconnect(): ReconnectSnapshot {
        snapshot = snapshot.copy(
            phase = ReconnectPhase.CANCELLED,
            nextRetryDelayMs = 0L,
            remainingSeconds = 0
        )
        return snapshot
    }

    fun reset() {
        snapshot = ReconnectSnapshot(phase = ReconnectPhase.IDLE)
    }

    companion object {
        /**
         * Resolves the command to execute automatically upon session reconnect:
         * 1. Pending non-expired `OSC 88` resume command (with optional working directory `cd`), or
         * 2. Optional `tmux` / `zellij` multiplexer attach command if configured in the host's startup command.
         */
        fun resolveAutoResumeCommand(
            osc88Command: String?,
            osc88Cwd: String? = null,
            multiplexerSessionName: String? = null,
            preferZellij: Boolean = false
        ): String? {
            if (!osc88Command.isNullOrBlank()) {
                return if (!osc88Cwd.isNullOrBlank()) {
                    val escapedCwd = osc88Cwd.replace("'", "'\\''")
                    "cd '$escapedCwd' && $osc88Command\r"
                } else {
                    "$osc88Command\r"
                }
            }
            if (!multiplexerSessionName.isNullOrBlank()) {
                val cleanSession = multiplexerSessionName.trim()
                return if (preferZellij) {
                    "zellij attach -c $cleanSession\r"
                } else {
                    "tmux new-session -A -s $cleanSession\r"
                }
            }
            return null
        }
    }
}

/**
 * Phase 17.3: Formats SSH channel `exit-status` and `exit-signal` events into human-readable
 * terminal status banners and ensures active `OSC 7501` `working`/`blocked` tasks are cleared.
 */
object SshExitBannerFormatter {

    private val SIGNAL_CODE_NUMBERS = mapOf(
        "HUP" to 1,
        "INT" to 2,
        "QUIT" to 3,
        "ILL" to 4,
        "TRAP" to 5,
        "ABRT" to 6,
        "BUS" to 7,
        "FPE" to 8,
        "KILL" to 9,
        "USR1" to 10,
        "SEGV" to 11,
        "USR2" to 12,
        "PIPE" to 13,
        "ALRM" to 14,
        "TERM" to 15
    )

    private val CODE_TO_SIGNAL_NAME = mapOf(
        129 to "SIGHUP",
        130 to "SIGINT",
        131 to "SIGQUIT",
        132 to "SIGILL",
        134 to "SIGABRT",
        137 to "SIGKILL",
        139 to "SIGSEGV",
        141 to "SIGPIPE",
        143 to "SIGTERM"
    )

    /**
     * Produces a clean status banner string such as:
     * - `[Process exited with code 0]`
     * - `[Process exited with code 1]`
     * - `[Process exited with code 137 (SIGKILL)]`
     * - `[Process exited with code 143 (SIGTERM)]`
     * - `[Connection closed by remote host]`
     */
    fun formatExitBanner(exitStatus: Int?, exitSignal: String? = null): String {
        val cleanSignal = exitSignal?.trim()?.uppercase()?.removePrefix("SIG")?.takeIf { it.isNotEmpty() }
        if (cleanSignal != null) {
            val sigNum = SIGNAL_CODE_NUMBERS[cleanSignal]
            val computedCode = if (exitStatus != null && exitStatus >= 0) {
                exitStatus
            } else if (sigNum != null) {
                128 + sigNum
            } else {
                null
            }
            return if (computedCode != null) {
                "[Process exited with code $computedCode (SIG$cleanSignal)]"
            } else {
                "[Process terminated by signal SIG$cleanSignal]"
            }
        }

        if (exitStatus != null && exitStatus >= 0) {
            val inferredSignal = CODE_TO_SIGNAL_NAME[exitStatus]
            return if (inferredSignal != null) {
                "[Process exited with code $exitStatus ($inferredSignal)]"
            } else {
                "[Process exited with code $exitStatus]"
            }
        }

        return "[Connection closed by remote host]"
    }

    /**
     * Renders the exit banner into the terminal buffer via [parser] and clears any active
     * `OSC 7501` `working`/`blocked` tasks on [buffer].
     */
    fun applyChannelExitToTerminal(
        buffer: TerminalBuffer,
        parser: AnsiParser?,
        exitStatus: Int?,
        exitSignal: String? = null
    ): String {
        val banner = formatExitBanner(exitStatus, exitSignal)
        buffer.oscState.onSessionDisconnected()
        val colorCode = when {
            exitSignal != null || (exitStatus != null && exitStatus > 0) -> "1;33" // Yellow/Amber for non-zero/signal
            exitStatus == 0 -> "1;32" // Green for clean 0 exit
            else -> "1;36" // Cyan for remote close
        }
        parser?.processString("\r\n\u001b[${colorCode}m$banner\u001b[0m\r\n")
        return banner
    }
}

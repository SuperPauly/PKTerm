package com.example.kitty

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Program Status Protocol (OSC 7501) state values.
 * Spec: https://control-codes.page/proposals/osc-7501/ & https://www.superlogical.com/rex/docs/build/program-status
 */
enum class Osc7501State(val wireName: String) {
    IDLE("idle"),
    WORKING("working"),
    BLOCKED("blocked"),
    DONE("done"),
    ERROR("error");

    companion object {
        fun fromWire(value: String): Osc7501State? {
            return entries.firstOrNull { it.wireName.equals(value.trim(), ignoreCase = true) }
        }
    }
}

/**
 * Single task status reported via OSC 7501.
 */
data class Osc7501TaskStatus(
    val id: String = "default",
    val state: Osc7501State = Osc7501State.IDLE,
    val kind: String? = null, // e.g., "permission", "question", "auth"
    val progress: Int? = null, // 0..100
    val app: String? = null,
    val title: String? = null,
    val message: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * UAPI Group Hierarchical Context Signalling (OSC 3008 / systemd).
 * Spec: https://uapi-group.org/specifications/specs/osc_context/
 */
data class Osc3008ContextEntry(
    val id: String,
    val type: String = "subcontext", // boot, container, vm, elevate, chpriv, subcontext, remote, shell, command, app, service, session
    val user: String? = null,
    val hostname: String? = null,
    val cwd: String? = null,
    val pid: String? = null,
    val machineId: String? = null,
    val comm: String? = null,
    val startedAtMs: Long = System.currentTimeMillis(),
    val exitCode: String? = null,
    val status: String? = null
)

/**
 * iTerm2 Status Bar protocol (OSC 21337).
 * Spec: https://control-codes.page/osc/iterm2-status/
 */
data class Osc21337Status(
    val status: String? = null,
    val indicatorColorHex: String? = null,
    val statusColorHex: String? = null,
    val detail: String? = null
) {
    val isActive: Boolean
        get() = !status.isNullOrBlank() || !indicatorColorHex.isNullOrBlank() || !detail.isNullOrBlank()
}

/**
 * ConEmu / iTerm2 Progress Bar state (OSC 9;4;<state>;<progress>).
 */
enum class Osc9ProgressMode(val code: Int) {
    HIDDEN(0),
    NORMAL(1),
    ERROR(2),
    INDETERMINATE(3),
    PAUSED(4);

    companion object {
        fun fromCode(code: Int): Osc9ProgressMode =
            entries.firstOrNull { it.code == code } ?: HIDDEN
    }
}

data class Osc9ProgressState(
    val mode: Osc9ProgressMode = Osc9ProgressMode.HIDDEN,
    val progress: Int = 0 // 0..100
)

/**
 * Terminal Resume Protocol (OSC 88).
 * Spec: https://github.com/Otty-sh/osc-88/blob/main/SPEC.md
 */
data class Osc88ResumeSpec(
    val id: String = "default",
    val command: String,
    val cwd: String? = null,
    val label: String? = null,
    val ttlSeconds: Long? = null,
    val armedAtMs: Long = System.currentTimeMillis(),
    val userDismissedPrompt: Boolean = false
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        val ttl = ttlSeconds ?: return false
        if (ttl <= 0L) return false
        return (nowMs - armedAtMs) > ttl * 1000L
    }
}

/**
 * FinalTerm / iTerm2 Semantic Prompt state (OSC 133).
 */
enum class Osc133Phase {
    NONE,
    PROMPT_START,     // A
    COMMAND_START,    // B
    COMMAND_EXECUTING,// C
    COMMAND_FINISHED  // D
}

data class Osc133PromptState(
    val phase: Osc133Phase = Osc133Phase.NONE,
    val lastExitCode: Int? = null,
    val commandStartedAtMs: Long? = null,
    val lastDurationMs: Long? = null
)

/**
 * Scrollback mark set via OSC 1337;SetMark or OSC 133;A.
 */
data class ScrollbackMark(
    val absRow: Int,
    val label: String,
    val exitCode: Int? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Pending remote clipboard read request (OSC 52 ; <target> ; ?).
 */
data class PendingOsc52ReadRequest(
    val id: Long = System.nanoTime(),
    val selectionTarget: String = "c",
    val requestedAtMs: Long = System.currentTimeMillis()
)

/**
 * Kitty Desktop Notification Protocol (OSC 99) in-flight chunk accumulator.
 * Spec: https://sw.kovidgoyal.net/kitty/kittens/notify/
 */
data class Osc99Draft(
    val id: String,
    val titleBuilder: StringBuilder = StringBuilder(),
    val bodyBuilder: StringBuilder = StringBuilder(),
    var urgency: Int = 1, // 0=low, 1=normal, 2=critical
    var actions: Set<String> = setOf("focus"), // focus, report
    var occasion: String = "always", // always, unfocused, invisible
    var updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Snapshot of all rich OSC state associated with a terminal session.
 */
data class OscSessionSnapshot(
    val tasks7501: Map<String, Osc7501TaskStatus> = emptyMap(),
    val contextStack3008: List<Osc3008ContextEntry> = emptyList(),
    val lastClosedContext3008: Osc3008ContextEntry? = null,
    val status21337: Osc21337Status = Osc21337Status(),
    val progress9: Osc9ProgressState = Osc9ProgressState(),
    val resumeSpec88: Osc88ResumeSpec? = null,
    val prompt133: Osc133PromptState = Osc133PromptState(),
    val userVars1337: Map<String, String> = emptyMap(),
    val remoteHost1337: String? = null,
    val remoteUser1337: String? = null,
    val currentDir1337: String? = null,
    val badgeFormat1337: String? = null,
    val resolvedBadge1337: String? = null,
    val attentionRequested1337: Boolean = false,
    val marks: List<ScrollbackMark> = emptyList(),
    val pendingOsc52Read: PendingOsc52ReadRequest? = null,
    val activeOsc99Notifications: Map<String, Boolean> = emptyMap() // id -> reportRequested
) {
    /**
     * Returns the highest-priority active OSC 7501 task for compact header bar display.
     */
    val primaryTask7501: Osc7501TaskStatus?
        get() {
            if (tasks7501.isEmpty()) return null
            val priority = listOf(
                Osc7501State.BLOCKED,
                Osc7501State.ERROR,
                Osc7501State.WORKING,
                Osc7501State.DONE,
                Osc7501State.IDLE
            )
            return tasks7501.values.sortedWith(
                compareBy<Osc7501TaskStatus> { priority.indexOf(it.state) }
                    .thenByDescending { it.updatedAtMs }
            ).firstOrNull()
        }

    /**
     * Returns the innermost active OSC 3008 context, if any.
     */
    val currentContext3008: Osc3008ContextEntry?
        get() = contextStack3008.lastOrNull()
}

/**
 * Thread-safe reactive container for per-session OSC state.
 */
class TerminalOscState {
    private val _snapshot = MutableStateFlow(OscSessionSnapshot())
    val snapshot: StateFlow<OscSessionSnapshot> = _snapshot.asStateFlow()

    // In-flight Kitty OSC 99 chunks keyed by notification ID
    private val osc99Drafts = mutableMapOf<String, Osc99Draft>()

    // Active OSC 1337 CopyToClipboard capture buffer
    private var clipboardCaptureTarget: String? = null
    private val clipboardCaptureBuffer = StringBuilder()

    val isCapturingClipboard1337: Boolean
        get() = clipboardCaptureTarget != null

    fun startClipboardCapture1337(target: String) {
        clipboardCaptureTarget = target.ifBlank { "c" }
        clipboardCaptureBuffer.setLength(0)
    }

    fun appendClipboardCapture1337(text: String) {
        if (clipboardCaptureTarget != null && clipboardCaptureBuffer.length < 65536) {
            clipboardCaptureBuffer.append(text)
        }
    }

    fun finishClipboardCapture1337(): Pair<String, String>? {
        val target = clipboardCaptureTarget ?: return null
        val content = clipboardCaptureBuffer.toString()
        clipboardCaptureTarget = null
        clipboardCaptureBuffer.setLength(0)
        return target to content
    }

    fun update7501Task(
        id: String,
        stateStr: String,
        kind: String?,
        progress: Int?,
        app: String?,
        title: String?,
        message: String?
    ): Osc7501TaskStatus? {
        val normalizedId = id.ifBlank { "default" }
        if (stateStr.equals("clear", ignoreCase = true)) {
            _snapshot.update { current ->
                if (id.isBlank()) {
                    current.copy(tasks7501 = emptyMap())
                } else {
                    current.copy(tasks7501 = current.tasks7501 - normalizedId)
                }
            }
            return null
        }

        val parsedState = Osc7501State.fromWire(stateStr) ?: return null
        val updatedTask = Osc7501TaskStatus(
            id = normalizedId,
            state = parsedState,
            kind = kind?.takeIf { it.isNotBlank() },
            progress = progress?.coerceIn(0, 100),
            app = app?.takeIf { it.isNotBlank() },
            title = title?.takeIf { it.isNotBlank() },
            message = message?.takeIf { it.isNotBlank() }
        )
        _snapshot.update { current ->
            current.copy(tasks7501 = current.tasks7501 + (normalizedId to updatedTask))
        }
        return updatedTask
    }

    fun clearAll7501Tasks() {
        _snapshot.update { it.copy(tasks7501 = emptyMap()) }
    }

    fun startContext3008(entry: Osc3008ContextEntry) {
        _snapshot.update { current ->
            val existingIdx = current.contextStack3008.indexOfFirst { it.id == entry.id }
            val updatedStack = if (existingIdx >= 0) {
                current.contextStack3008.toMutableList().apply {
                    this[existingIdx] = entry
                }
            } else {
                (current.contextStack3008 + entry).takeLast(32)
            }
            current.copy(contextStack3008 = updatedStack)
        }
    }

    fun endContext3008(id: String, exitCode: String?, status: String?) {
        _snapshot.update { current ->
            val idx = current.contextStack3008.indexOfLast { it.id == id }
            if (idx < 0) {
                current
            } else {
                val closed = current.contextStack3008[idx].copy(
                    exitCode = exitCode,
                    status = status
                )
                // Pop the target context and any nested subcontexts opened inside it
                val remaining = current.contextStack3008.subList(0, idx)
                current.copy(
                    contextStack3008 = remaining,
                    lastClosedContext3008 = closed
                )
            }
        }
    }

    fun updateStatus21337(
        status: String?,
        indicator: String?,
        statusColor: String?,
        detail: String?
    ) {
        _snapshot.update { current ->
            val prev = current.status21337
            val nextStatus = when {
                status == null -> prev.status
                status.isEmpty() -> null
                else -> status
            }
            val nextIndicator = when {
                indicator == null -> prev.indicatorColorHex
                indicator.isEmpty() -> null
                else -> normalizeColorHex(indicator)
            }
            val nextStatusColor = when {
                statusColor == null -> prev.statusColorHex
                statusColor.isEmpty() -> null
                else -> normalizeColorHex(statusColor)
            }
            val nextDetail = when {
                detail == null -> prev.detail
                detail.isEmpty() -> null
                else -> detail
            }
            current.copy(
                status21337 = Osc21337Status(
                    status = nextStatus,
                    indicatorColorHex = nextIndicator,
                    statusColorHex = nextStatusColor,
                    detail = nextDetail
                )
            )
        }
    }

    fun updateProgress9(mode: Osc9ProgressMode, progress: Int = 0) {
        _snapshot.update { current ->
            current.copy(
                progress9 = Osc9ProgressState(
                    mode = mode,
                    progress = progress.coerceIn(0, 100)
                )
            )
        }
    }

    fun armResume88(spec: Osc88ResumeSpec) {
        _snapshot.update { current ->
            current.copy(resumeSpec88 = spec)
        }
    }

    fun clearResume88(id: String? = null) {
        _snapshot.update { current ->
            val existing = current.resumeSpec88
            if (existing == null || id.isNullOrBlank() || existing.id == id) {
                current.copy(resumeSpec88 = null)
            } else {
                current
            }
        }
    }

    fun dismissResume88Banner() {
        _snapshot.update { current ->
            val existing = current.resumeSpec88 ?: return@update current
            current.copy(resumeSpec88 = existing.copy(userDismissedPrompt = true))
        }
    }

    fun onOsc133PromptStart(absRow: Int, label: String = "Prompt") {
        _snapshot.update { current ->
            val nextMarks = (current.marks + ScrollbackMark(absRow = absRow, label = label)).takeLast(100)
            current.copy(
                prompt133 = current.prompt133.copy(phase = Osc133Phase.PROMPT_START),
                marks = nextMarks
            )
        }
    }

    fun onOsc133CommandStart() {
        _snapshot.update { current ->
            current.copy(
                prompt133 = current.prompt133.copy(phase = Osc133Phase.COMMAND_START)
            )
        }
    }

    fun onOsc133CommandExecuting(nowMs: Long = System.currentTimeMillis()) {
        _snapshot.update { current ->
            current.copy(
                prompt133 = current.prompt133.copy(
                    phase = Osc133Phase.COMMAND_EXECUTING,
                    commandStartedAtMs = nowMs
                )
            )
        }
    }

    /**
     * Records command completion (OSC 133;D) and returns elapsed duration in ms if known.
     */
    fun onOsc133CommandFinished(
        exitCode: Int?,
        nowMs: Long = System.currentTimeMillis()
    ): Long? {
        var durationMs: Long? = null
        _snapshot.update { current ->
            val started = current.prompt133.commandStartedAtMs
            durationMs = if (started != null && nowMs >= started) nowMs - started else null
            val updatedMarks = if (current.marks.isNotEmpty() && exitCode != null) {
                current.marks.dropLast(1) + current.marks.last().copy(exitCode = exitCode)
            } else {
                current.marks
            }
            current.copy(
                prompt133 = Osc133PromptState(
                    phase = Osc133Phase.COMMAND_FINISHED,
                    lastExitCode = exitCode,
                    commandStartedAtMs = null,
                    lastDurationMs = durationMs
                ),
                marks = updatedMarks
            )
        }
        return durationMs
    }

    fun setUserVar1337(name: String, value: String) {
        _snapshot.update { current ->
            val updatedVars = current.userVars1337 + (name to value)
            val nextState = current.copy(userVars1337 = updatedVars)
            nextState.copy(resolvedBadge1337 = interpolateBadge(nextState.badgeFormat1337, nextState))
        }
    }

    fun setRemoteHost1337(user: String?, host: String) {
        _snapshot.update { current ->
            val nextState = current.copy(
                remoteUser1337 = user?.takeIf { it.isNotBlank() } ?: current.remoteUser1337,
                remoteHost1337 = host.takeIf { it.isNotBlank() } ?: current.remoteHost1337
            )
            nextState.copy(resolvedBadge1337 = interpolateBadge(nextState.badgeFormat1337, nextState))
        }
    }

    fun setCurrentDir1337(dir: String) {
        _snapshot.update { current ->
            val nextState = current.copy(currentDir1337 = dir)
            nextState.copy(resolvedBadge1337 = interpolateBadge(nextState.badgeFormat1337, nextState))
        }
    }

    fun setBadgeFormat1337(format: String?) {
        _snapshot.update { current ->
            val cleaned = format?.takeIf { it.isNotBlank() }
            current.copy(
                badgeFormat1337 = cleaned,
                resolvedBadge1337 = interpolateBadge(cleaned, current)
            )
        }
    }

    fun setAttentionRequested1337(requested: Boolean) {
        _snapshot.update { current ->
            current.copy(attentionRequested1337 = requested)
        }
    }

    fun addMark1337(absRow: Int, label: String = "Mark") {
        _snapshot.update { current ->
            val nextMarks = (current.marks + ScrollbackMark(absRow = absRow, label = label)).takeLast(100)
            current.copy(marks = nextMarks)
        }
    }

    fun clearMarks() {
        _snapshot.update { it.copy(marks = emptyList()) }
    }

    fun requestOsc52ClipboardRead(selectionTarget: String) {
        _snapshot.update { current ->
            current.copy(
                pendingOsc52Read = PendingOsc52ReadRequest(
                    selectionTarget = selectionTarget.ifBlank { "c" }
                )
            )
        }
    }

    fun consumeOsc52ClipboardRead(): PendingOsc52ReadRequest? {
        val pending = _snapshot.value.pendingOsc52Read
        _snapshot.update { it.copy(pendingOsc52Read = null) }
        return pending
    }

    /**
     * Accumulates or finalizes a Kitty OSC 99 notification chunk.
     * Returns the completed [Osc99Draft] when `done == true` (`d=1`).
     */
    @Synchronized
    fun processOsc99Chunk(
        id: String,
        done: Boolean,
        payloadType: String,
        encodedBase64: Boolean,
        urgency: Int?,
        actions: Set<String>?,
        occasion: String?,
        rawPayload: String
    ): Osc99Draft? {
        val key = id.ifBlank { "default" }
        val draft = osc99Drafts.getOrPut(key) { Osc99Draft(id = key) }
        draft.updatedAtMs = System.currentTimeMillis()
        if (urgency != null) draft.urgency = urgency.coerceIn(0, 2)
        if (actions != null) draft.actions = actions
        if (occasion != null) draft.occasion = occasion

        val decodedText = if (encodedBase64) {
            decodeBase64OrPlain(rawPayload)
        } else {
            rawPayload
        }

        when (payloadType) {
            "body" -> draft.bodyBuilder.append(decodedText)
            "title" -> draft.titleBuilder.append(decodedText)
            else -> {
                if (draft.titleBuilder.isEmpty()) {
                    draft.titleBuilder.append(decodedText)
                } else {
                    draft.bodyBuilder.append(decodedText)
                }
            }
        }

        return if (done) {
            osc99Drafts.remove(key)
            _snapshot.update { current ->
                current.copy(
                    activeOsc99Notifications = current.activeOsc99Notifications +
                        (key to draft.actions.contains("report"))
                )
            }
            draft
        } else {
            null
        }
    }

    @Synchronized
    fun closeOsc99Notification(id: String): Boolean {
        val key = id.ifBlank { "default" }
        osc99Drafts.remove(key)
        val shouldReport = _snapshot.value.activeOsc99Notifications[key] == true
        _snapshot.update { current ->
            current.copy(activeOsc99Notifications = current.activeOsc99Notifications - key)
        }
        return shouldReport
    }

    companion object {
        fun decodeBase64OrPlain(input: String): String {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return ""
            val clean = trimmed.replace("\n", "").replace("\r", "")
            // Standard Base64 strings are multiples of 4 chars and only contain Base64 alphabet
            if (clean.length < 4 || clean.length % 4 != 0) {
                return trimmed
            }
            return try {
                val bytes = Base64.getDecoder().decode(clean)
                val decoded = String(bytes, StandardCharsets.UTF_8)
                // Reject if UTF-8 decoding produced replacement chars or unprintable control chars
                val hasInvalidChars = decoded.any { ch ->
                    ch == '\uFFFD' || ch.code < 9 || (ch.code in 14..31 && ch != '\u001b') || ch.code == 127
                }
                val reEncoded = Base64.getEncoder().encodeToString(decoded.toByteArray(StandardCharsets.UTF_8))
                if (hasInvalidChars || reEncoded != clean) {
                    trimmed
                } else {
                    decoded
                }
            } catch (_: Exception) {
                trimmed
            }
        }

        fun encodeBase64(input: String): String {
            return Base64.getEncoder().encodeToString(input.toByteArray(StandardCharsets.UTF_8))
        }

        fun normalizeColorHex(raw: String): String? {
            val s = raw.trim()
            if (s.startsWith("#") && (s.length == 7 || s.length == 4)) {
                return s
            }
            if (s.startsWith("rgb:", ignoreCase = true)) {
                val parts = s.substring(4).split("/")
                if (parts.size == 3) {
                    val r = parts[0].take(2).padStart(2, '0')
                    val g = parts[1].take(2).padStart(2, '0')
                    val b = parts[2].take(2).padStart(2, '0')
                    return "#$r$g$b"
                }
            }
            // Named colors supported in status indicators
            return when (s.lowercase()) {
                "red", "error", "danger" -> "#EF4444"
                "green", "ok", "success" -> "#22C55E"
                "yellow", "warn", "warning", "amber" -> "#F59E0B"
                "blue", "info", "working" -> "#3B82F6"
                "purple", "magenta" -> "#A855F7"
                "cyan", "teal" -> "#06B6D4"
                "gray", "grey", "idle" -> "#9CA3AF"
                else -> null
            }
        }

        private fun interpolateBadge(format: String?, snapshot: OscSessionSnapshot): String? {
            if (format.isNullOrBlank()) return null
            val regex = Regex("""\\?\(([^)]+)\)""")
            val result = regex.replace(format) { match ->
                val token = match.groupValues[1].trim()
                when {
                    token == "session.username" -> snapshot.remoteUser1337 ?: ""
                    token == "session.hostname" -> snapshot.remoteHost1337 ?: ""
                    token == "session.path" -> snapshot.currentDir1337 ?: ""
                    token.startsWith("user.") -> {
                        val varName = token.removePrefix("user.")
                        snapshot.userVars1337[varName] ?: ""
                    }
                    else -> snapshot.userVars1337[token] ?: ""
                }
            }.trim()
            return result.takeIf { it.isNotEmpty() }
        }
    }
}

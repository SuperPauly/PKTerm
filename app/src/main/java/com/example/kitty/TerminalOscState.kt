package com.example.kitty

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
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
    val id: String = "",
    val state: Osc7501State = Osc7501State.IDLE,
    val kind: String? = null, // e.g., "permission", "question", "auth"
    val progress: Int? = null, // 0..100
    val app: String? = null,
    val title: String? = null,
    val message: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val seen: Boolean = false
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
 * Per-command security policy for untrusted remote OSC sequences.
 */
enum class OscCommandPolicy(val wireName: String) {
    ALLOW("allow"),
    ASK("ask"),
    IGNORE("ignore"),
    BLOCKED("blocked");

    companion object {
        fun fromWire(value: String?, default: OscCommandPolicy): OscCommandPolicy {
            if (value.isNullOrBlank()) return default
            return entries.firstOrNull { it.wireName.equals(value.trim(), ignoreCase = true) } ?: default
        }
    }
}

/**
 * Configurable security policies for OSC 9 (iTerm2 notification + ConEmu `9;1`–`9;12`).
 * Defaults follow the Phase 9 security specification table.
 */
data class Osc9PolicyConfig(
    val desktopNotification: OscCommandPolicy = OscCommandPolicy.ALLOW,
    val sleep9_1: OscCommandPolicy = OscCommandPolicy.IGNORE,
    val messageBox9_2: OscCommandPolicy = OscCommandPolicy.ASK,
    val tabTitle9_3: OscCommandPolicy = OscCommandPolicy.ALLOW,
    val progress9_4: OscCommandPolicy = OscCommandPolicy.ALLOW,
    val waitKey9_5: OscCommandPolicy = OscCommandPolicy.ASK,
    val runMacro9_6: OscCommandPolicy = OscCommandPolicy.IGNORE,
    val runProcess9_7: OscCommandPolicy = OscCommandPolicy.BLOCKED,
    val envVar9_8: OscCommandPolicy = OscCommandPolicy.IGNORE,
    val cwd9_9: OscCommandPolicy = OscCommandPolicy.ALLOW,
    val xtermEmulation9_10: OscCommandPolicy = OscCommandPolicy.ALLOW,
    val comment9_11: OscCommandPolicy = OscCommandPolicy.ALLOW,
    val promptStart9_12: OscCommandPolicy = OscCommandPolicy.ALLOW
) {
    /** `9;7` ("Run a process") is permanently blocked regardless of caller input. */
    val effectiveRunProcess9_7: OscCommandPolicy
        get() = OscCommandPolicy.BLOCKED

    /** `9;8` ("Environment variable") is permanently ignored regardless of caller input. */
    val effectiveEnvVar9_8: OscCommandPolicy
        get() = OscCommandPolicy.IGNORE
}

/**
 * Parsed representation of an `OSC 9` payload.
 */
sealed interface ParsedOsc9 {
    data class ConEmuCommand(val subcommand: Int, val args: List<String>) : ParsedOsc9
    data class DesktopNotification(val message: String) : ParsedOsc9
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

        fun fromCodeOrNull(code: Int): Osc9ProgressMode? =
            entries.firstOrNull { it.code == code }
    }
}

data class Osc9ProgressState(
    val mode: Osc9ProgressMode = Osc9ProgressMode.HIDDEN,
    val progress: Int = 0 // 0..100
)

/**
 * ConEmu `OSC 9;1;ms` non-blocking reader pause request (clamped to `0..10000` ms).
 */
data class Osc9SleepState(
    val durationMs: Int,
    val requiresConfirmation: Boolean = false,
    val requestedAtMs: Long = System.currentTimeMillis()
)

/**
 * ConEmu `OSC 9;2;"text"` queued in-app modal message box request.
 */
data class Osc9MessageBoxRequest(
    val id: Long = System.nanoTime(),
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * ConEmu `OSC 9;5` non-blocking wait-for-key state.
 */
data class Osc9WaitKeyState(
    val active: Boolean = false,
    val message: String = "Press Enter, Space or Esc to continue",
    val requestedAtMs: Long = System.currentTimeMillis()
)

/**
 * ConEmu `OSC 9;6;"macro"` confirmation request for a user-saved macro marked `allowRemoteTrigger`.
 */
data class Osc9MacroRequest(
    val id: Long = System.nanoTime(),
    val macroName: String,
    val macroId: String? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Audit record for blocked ConEmu commands (such as `OSC 9;7;"cmd"`).
 */
data class Osc9BlockedCommand(
    val subcommand: Int = 7,
    val command: String,
    val status: String = "blocked",
    val timestampMs: Long = System.currentTimeMillis()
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
 * Structured command block model tracked via OSC 133, OSC 633, or OSC 3008.
 * Capped at 256 blocks per session.
 */
data class CommandBlock(
    val id: Long,
    val promptStartRow: Long,
    val commandStartRow: Long? = null,
    val outputStartRow: Long? = null,
    val outputEndRow: Long? = null,
    val cmdline: String? = null,
    val exitCode: Int? = null,
    val finished: Boolean = false,
    val promptKind: String? = null,
    val superseded: Boolean = false,
    val startTimeMs: Long = System.currentTimeMillis(),
    val endTimeMs: Long? = null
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
    val sleep9: Osc9SleepState? = null,
    val messageBoxQueue9: List<Osc9MessageBoxRequest> = emptyList(),
    val tabTitle9: String? = null,
    val waitKey9: Osc9WaitKeyState = Osc9WaitKeyState(),
    val pendingMacro9_6: Osc9MacroRequest? = null,
    val blockedCommands9_7: List<Osc9BlockedCommand> = emptyList(),
    val xtermEmulationMode9_10: Int? = null,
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
    val activeOsc99Notifications: Map<String, Boolean> = emptyMap(), // id -> reportRequested
    val commandBlocks: List<CommandBlock> = emptyList(),
    val sbqueryEnabled: Boolean = false
) {
    /**
     * Returns the highest-priority active OSC 7501 task for compact header bar display.
     */
    val primaryTask7501: Osc7501TaskStatus?
        get() {
            if (tasks7501.isEmpty()) return null
            fun rank(t: Osc7501TaskStatus): Int = when {
                t.state == Osc7501State.BLOCKED -> 0
                t.state == Osc7501State.ERROR && !t.seen -> 1
                t.state == Osc7501State.DONE && !t.seen -> 2
                t.state == Osc7501State.WORKING -> 3
                t.state == Osc7501State.IDLE -> 4
                t.state == Osc7501State.ERROR && t.seen -> 5
                t.state == Osc7501State.DONE && t.seen -> 6
                else -> 7
            }
            return tasks7501.values.sortedWith(
                compareBy<Osc7501TaskStatus> { rank(it) }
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

    @Volatile
    var osc9PolicyConfig: Osc9PolicyConfig = Osc9PolicyConfig()

    @Volatile
    var decMode2034Policy: OscCommandPolicy = OscCommandPolicy.ALLOW

    private var nextBlockId: Long = 1L
    private val commandBlocksLock = Any()
    private val _commandBlocks = ArrayList<CommandBlock>(256)
    val commandBlocks: List<CommandBlock>
        get() = synchronized(commandBlocksLock) { _commandBlocks.toList() }

    private var sbqueryActiveToken: IntArray? = null
    private var sbqueryWatermarkBlockId: Long = 0L

    val isSbqueryEnabled: Boolean
        get() = sbqueryActiveToken != null

    // Rate-limiting & deduplication state for untrusted OSC 9 desktop notifications
    private var lastOsc9NotificationMessage: String = ""
    private var lastOsc9NotificationAtMs: Long = 0L
    private val osc9RecentNotificationTimestamps = ArrayDeque<Long>()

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
        message: String?,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<Osc7501TaskStatus?, Boolean> {
        if (stateStr.equals("clear", ignoreCase = true)) {
            _snapshot.update { current ->
                if (id.isEmpty()) {
                    current.copy(tasks7501 = emptyMap())
                } else {
                    val remaining = current.tasks7501.filterNot { (k, _) ->
                        k == id || k.startsWith("$id/")
                    }
                    current.copy(tasks7501 = remaining)
                }
            }
            return Pair(null, false)
        }

        val parsedState = Osc7501State.fromWire(stateStr) ?: return Pair(null, false)
        var resultingTask: Osc7501TaskStatus? = null
        var shouldNotify = false

        _snapshot.update { current ->
            val resolvedApp = app ?: findAncestorApp(id, current.tasks7501)
            val existing = current.tasks7501[id]
            val isIdentical = existing != null &&
                existing.state == parsedState &&
                existing.kind == kind &&
                existing.progress == progress &&
                existing.app == resolvedApp &&
                existing.title == title &&
                existing.message == message

            val newSeen = if (isIdentical) existing.seen else false
            val task = Osc7501TaskStatus(
                id = id,
                state = parsedState,
                kind = kind,
                progress = progress,
                app = resolvedApp,
                title = title,
                message = message,
                updatedAtMs = nowMs,
                seen = newSeen
            )
            resultingTask = task

            val isTargetState = parsedState == Osc7501State.BLOCKED ||
                parsedState == Osc7501State.ERROR ||
                parsedState == Osc7501State.DONE
            val hasTransitioned = existing == null ||
                existing.state != parsedState ||
                existing.kind != kind ||
                existing.title != title ||
                existing.message != message
            shouldNotify = isTargetState && hasTransitioned

            val updatedMap = if (existing == null && current.tasks7501.size >= MAX_OSC7501_RECORDS_PER_TAB) {
                val oldestKey = current.tasks7501.minByOrNull { it.value.updatedAtMs }?.key
                val mapWithEviction = if (oldestKey != null) current.tasks7501 - oldestKey else current.tasks7501
                mapWithEviction + (id to task)
            } else {
                current.tasks7501 + (id to task)
            }
            current.copy(tasks7501 = updatedMap)
        }

        return Pair(resultingTask, shouldNotify)
    }

    fun markTasks7501Seen() {
        _snapshot.update { current ->
            val updated = current.tasks7501.mapValues { (_, task) ->
                if (!task.seen && (task.state == Osc7501State.DONE || task.state == Osc7501State.ERROR)) {
                    task.copy(seen = true)
                } else {
                    task
                }
            }
            current.copy(tasks7501 = updated)
        }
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
        val effectiveProgress = when (mode) {
            Osc9ProgressMode.HIDDEN, Osc9ProgressMode.INDETERMINATE -> 0
            else -> progress.coerceIn(0, 100)
        }
        _snapshot.update { current ->
            current.copy(
                progress9 = Osc9ProgressState(
                    mode = mode,
                    progress = effectiveProgress
                )
            )
        }
    }

    fun requestSleep9(durationMs: Int, requiresConfirmation: Boolean = false) {
        val clamped = durationMs.coerceIn(0, MAX_OSC9_SLEEP_MS)
        if (clamped <= 0) {
            _snapshot.update { it.copy(sleep9 = null) }
            return
        }
        _snapshot.update { current ->
            current.copy(
                sleep9 = Osc9SleepState(
                    durationMs = clamped,
                    requiresConfirmation = requiresConfirmation
                )
            )
        }
    }

    fun clearSleep9() {
        _snapshot.update { it.copy(sleep9 = null) }
    }

    fun enqueueMessageBox9(rawText: String): Osc9MessageBoxRequest? {
        val cleaned = sanitizeOscText(rawText, MAX_OSC9_ARG_LENGTH).trim()
        if (cleaned.isEmpty()) return null
        val req = Osc9MessageBoxRequest(text = cleaned)
        _snapshot.update { current ->
            val updatedQueue = (current.messageBoxQueue9 + req).takeLast(MAX_MESSAGE_BOX_QUEUE)
            current.copy(messageBoxQueue9 = updatedQueue)
        }
        return req
    }

    fun dismissNextMessageBox9() {
        _snapshot.update { current ->
            if (current.messageBoxQueue9.isEmpty()) {
                current
            } else {
                current.copy(messageBoxQueue9 = current.messageBoxQueue9.drop(1))
            }
        }
    }

    fun clearMessageBoxes9() {
        _snapshot.update { it.copy(messageBoxQueue9 = emptyList()) }
    }

    fun setTabTitle9(sanitizedTitle: String) {
        _snapshot.update { current ->
            current.copy(tabTitle9 = sanitizedTitle)
        }
    }

    fun setWaitKey9(active: Boolean, message: String = "Press Enter, Space or Esc to continue") {
        _snapshot.update { current ->
            current.copy(
                waitKey9 = Osc9WaitKeyState(
                    active = active,
                    message = message
                )
            )
        }
    }

    fun clearWaitKey9() {
        _snapshot.update { current ->
            if (!current.waitKey9.active) current
            else current.copy(waitKey9 = Osc9WaitKeyState(active = false))
        }
    }

    fun requestMacro9_6(macroName: String, macroId: String? = null): Osc9MacroRequest? {
        val cleaned = sanitizeOscText(macroName, MAX_OSC9_ARG_LENGTH).trim()
        if (cleaned.isEmpty()) return null
        val req = Osc9MacroRequest(macroName = cleaned, macroId = macroId)
        _snapshot.update { current ->
            current.copy(pendingMacro9_6 = req)
        }
        return req
    }

    fun consumeMacro9_6(): Osc9MacroRequest? {
        val pending = _snapshot.value.pendingMacro9_6
        _snapshot.update { it.copy(pendingMacro9_6 = null) }
        return pending
    }

    fun recordBlockedCommand9_7(rawCommand: String): Osc9BlockedCommand {
        val cleaned = sanitizeOscText(rawCommand, MAX_OSC9_ARG_LENGTH).trim()
        val entry = Osc9BlockedCommand(
            subcommand = 7,
            command = cleaned,
            status = "blocked"
        )
        _snapshot.update { current ->
            val updated = (current.blockedCommands9_7 + entry).takeLast(MAX_BLOCKED_COMMANDS_HISTORY)
            current.copy(blockedCommands9_7 = updated)
        }
        return entry
    }

    fun setXtermEmulationMode9_10(mode: Int) {
        _snapshot.update { current ->
            current.copy(xtermEmulationMode9_10 = mode)
        }
    }

    /**
     * Clears transient session-scoped OSC 9 state (progress bar `9;4`, reader pause `9;1`,
     * wait-for-key `9;5`) and drops active `working` and `blocked` OSC 7501 tasks when an SSH
     * session disconnects (done and error tasks survive).
     */
    fun onSessionDisconnected() {
        _snapshot.update { current ->
            val remaining7501 = current.tasks7501.filterValues { task ->
                task.state != Osc7501State.WORKING && task.state != Osc7501State.BLOCKED
            }
            current.copy(
                tasks7501 = remaining7501,
                progress9 = Osc9ProgressState(Osc9ProgressMode.HIDDEN, 0),
                sleep9 = null,
                waitKey9 = Osc9WaitKeyState(active = false)
            )
        }
    }

    /**
     * Deduplicates and rate-limits untrusted `OSC 9 ; message` notifications so hostile output
     * cannot spam the user.
     */
    @Synchronized
    fun shouldDispatchOsc9Notification(
        message: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (message.isBlank()) return false
        if (message == lastOsc9NotificationMessage && (nowMs - lastOsc9NotificationAtMs) < OSC9_DEDUPE_WINDOW_MS) {
            return false
        }
        while (osc9RecentNotificationTimestamps.isNotEmpty() &&
            (nowMs - osc9RecentNotificationTimestamps.first()) >= OSC9_RATE_LIMIT_WINDOW_MS
        ) {
            osc9RecentNotificationTimestamps.removeFirst()
        }
        if (osc9RecentNotificationTimestamps.size >= OSC9_RATE_LIMIT_MAX_BURST) {
            return false
        }
        lastOsc9NotificationMessage = message
        lastOsc9NotificationAtMs = nowMs
        osc9RecentNotificationTimestamps.addLast(nowMs)
        return true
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
            val lastMark = current.marks.lastOrNull()
            val nextMarks = if (lastMark != null && lastMark.absRow == absRow) {
                current.marks
            } else {
                (current.marks + ScrollbackMark(absRow = absRow, label = label)).takeLast(100)
            }
            val remaining7501 = current.tasks7501.filterValues { task ->
                task.state == Osc7501State.DONE || task.state == Osc7501State.ERROR
            }
            current.copy(
                prompt133 = current.prompt133.copy(phase = Osc133Phase.PROMPT_START),
                marks = nextMarks,
                tasks7501 = remaining7501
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

    private fun publishCommandBlocks() {
        val list = synchronized(commandBlocksLock) { _commandBlocks.toList() }
        _snapshot.update { it.copy(commandBlocks = list) }
    }

    fun onCommandPromptStart(
        absRow: Long,
        promptKind: String? = null,
        redraw: Boolean = false,
        label: String = "Prompt"
    ) {
        synchronized(commandBlocksLock) {
            val last = _commandBlocks.lastOrNull()
            if ((redraw || promptKind == "r") && last != null && !last.finished && last.commandStartRow == null && last.outputStartRow == null) {
                _commandBlocks[_commandBlocks.lastIndex] = last.copy(
                    promptStartRow = absRow,
                    promptKind = promptKind ?: last.promptKind
                )
                publishCommandBlocks()
                onOsc133PromptStart(absRow.toInt(), label)
                return
            }
            if (last != null && !last.finished) {
                val isSuperseded = (last.outputStartRow == null)
                _commandBlocks[_commandBlocks.lastIndex] = last.copy(
                    superseded = isSuperseded,
                    finished = true,
                    endTimeMs = System.currentTimeMillis()
                )
            }
            val newBlock = CommandBlock(
                id = nextBlockId++,
                promptStartRow = absRow,
                promptKind = promptKind,
                startTimeMs = System.currentTimeMillis()
            )
            _commandBlocks.add(newBlock)
            if (_commandBlocks.size > MAX_COMMAND_BLOCKS) {
                _commandBlocks.removeAt(0)
            }
            publishCommandBlocks()
        }
        onOsc133PromptStart(absRow.toInt(), label)
    }

    fun onCommandInputStart(absRow: Long) {
        synchronized(commandBlocksLock) {
            val last = _commandBlocks.lastOrNull()
            if (last != null && !last.finished && last.commandStartRow == null) {
                _commandBlocks[_commandBlocks.lastIndex] = last.copy(commandStartRow = absRow)
                publishCommandBlocks()
            }
        }
        onOsc133CommandStart()
    }

    fun onCommandOutputStart(
        absRow: Long,
        cmdline: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        synchronized(commandBlocksLock) {
            val last = _commandBlocks.lastOrNull()
            if (last != null && !last.finished) {
                _commandBlocks[_commandBlocks.lastIndex] = last.copy(
                    outputStartRow = absRow,
                    cmdline = cmdline ?: last.cmdline
                )
                publishCommandBlocks()
            }
        }
        onOsc133CommandExecuting(nowMs)
    }

    fun onCommandExecutionFinished(
        absRow: Long,
        exitCode: Int?,
        nowMs: Long = System.currentTimeMillis()
    ): Long? {
        var durationMs: Long? = null
        synchronized(commandBlocksLock) {
            val last = _commandBlocks.lastOrNull()
            if (last != null && !last.finished) {
                durationMs = if (nowMs >= last.startTimeMs) nowMs - last.startTimeMs else null
                _commandBlocks[_commandBlocks.lastIndex] = last.copy(
                    outputEndRow = absRow,
                    exitCode = exitCode,
                    finished = true,
                    endTimeMs = nowMs
                )
                publishCommandBlocks()
            }
        }
        val elapsed = onOsc133CommandFinished(exitCode, nowMs)
        return durationMs ?: elapsed
    }

    fun setLastBlockCommandLine(cmdline: String) {
        synchronized(commandBlocksLock) {
            val last = _commandBlocks.lastOrNull()
            if (last != null && !last.finished) {
                _commandBlocks[_commandBlocks.lastIndex] = last.copy(cmdline = cmdline)
                publishCommandBlocks()
            }
        }
    }

    fun setLastBlockPromptProperty(prop: String) {
        synchronized(commandBlocksLock) {
            val last = _commandBlocks.lastOrNull()
            if (last != null && !last.finished) {
                val eq = prop.indexOf('=')
                val k = if (eq > 0) prop.substring(0, eq).trim() else prop.trim()
                val v = if (eq > 0) prop.substring(eq + 1).trim() else ""
                if (k.equals("k", ignoreCase = true)) {
                    _commandBlocks[_commandBlocks.lastIndex] = last.copy(promptKind = v)
                    publishCommandBlocks()
                }
            }
        }
    }

    fun enableSbquery(): IntArray? {
        if (decMode2034Policy == OscCommandPolicy.IGNORE || decMode2034Policy == OscCommandPolicy.BLOCKED) {
            return null
        }
        val rng = java.security.SecureRandom()
        val token = intArrayOf(
            rng.nextInt(65535),
            rng.nextInt(65535),
            rng.nextInt(65535),
            rng.nextInt(65535)
        )
        sbqueryActiveToken = token
        synchronized(commandBlocksLock) {
            val last = _commandBlocks.lastOrNull()
            sbqueryWatermarkBlockId = if (last != null) {
                if (last.commandStartRow != null || last.outputStartRow != null || last.finished) {
                    last.id + 1L
                } else {
                    last.id
                }
            } else {
                1L
            }
        }
        _snapshot.update { it.copy(sbqueryEnabled = true) }
        return token
    }

    fun disableSbquery() {
        sbqueryActiveToken = null
        sbqueryWatermarkBlockId = 0L
        _snapshot.update { it.copy(sbqueryEnabled = false) }
    }

    fun resetSbquery() {
        disableSbquery()
    }

    fun validateSbqueryToken(t1: Int, t2: Int, t3: Int, t4: Int): Boolean {
        val active = sbqueryActiveToken ?: return false
        if (t1 !in 0..65534 || t2 !in 0..65534 || t3 !in 0..65534 || t4 !in 0..65534) return false
        val diff = (active[0] xor t1) or (active[1] xor t2) or (active[2] xor t3) or (active[3] xor t4)
        return diff == 0
    }

    fun getSbqueryWatermark(): Long = sbqueryWatermarkBlockId

    fun getCommandBlocksForSbquery(ps: Int, pn: Int): List<CommandBlock> {
        synchronized(commandBlocksLock) {
            val valid = _commandBlocks.filter { block ->
                block.id >= sbqueryWatermarkBlockId && !block.superseded
            }
            return when (ps) {
                0, 1 -> {
                    val completed = valid.filter { it.finished }
                    val count = if (pn > 0) pn else 1
                    completed.takeLast(count)
                }
                2 -> {
                    val completed = valid.filter { it.finished }
                    val count = if (pn > 0) pn else 1
                    completed.takeLast(count)
                }
                3 -> {
                    val inProgress = valid.filter { !it.finished && (it.commandStartRow != null || it.outputStartRow != null) }
                    inProgress.takeLast(1)
                }
                else -> emptyList()
            }
        }
    }

    fun getCommandBlockById(id: Long): CommandBlock? {
        return synchronized(commandBlocksLock) {
            _commandBlocks.firstOrNull { it.id == id }
        }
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
        const val MAX_COMMAND_BLOCKS = 256
        const val MAX_OSC9_ARG_LENGTH = 512
        const val MAX_TAB_TITLE_LENGTH = 160
        const val MAX_OSC9_SLEEP_MS = 10000
        const val MAX_MESSAGE_BOX_QUEUE = 8
        const val MAX_BLOCKED_COMMANDS_HISTORY = 32
        const val OSC9_DEDUPE_WINDOW_MS = 2000L
        const val OSC9_RATE_LIMIT_WINDOW_MS = 5000L
        const val OSC9_RATE_LIMIT_MAX_BURST = 5

        const val MAX_OSC7501_BODY_LENGTH = 4096
        const val MAX_OSC7501_KEY_LENGTH = 16
        const val MAX_OSC7501_APP_LENGTH = 32
        const val MAX_OSC7501_ID_LENGTH = 128
        const val MAX_OSC7501_ID_SEGMENT_LENGTH = 32
        const val MAX_OSC7501_ID_DEPTH = 8
        const val MAX_OSC7501_TITLE_B64_LENGTH = 256
        const val MAX_OSC7501_TITLE_DECODED_LENGTH = 192
        const val MAX_OSC7501_MSG_B64_LENGTH = 2732
        const val MAX_OSC7501_MSG_DECODED_LENGTH = 2048
        const val MAX_OSC7501_RECORDS_PER_TAB = 64

        /**
         * Validates hierarchical `id` for OSC 7501:
         * - Root record has no id (`""`).
         * - Otherwise, 1..8 segments separated by `/`, each 1..32 chars, chars in `[A-Za-z0-9_.+-]`.
         * - Total length <= 128 chars.
         */
        fun isValidOsc7501Id(id: String): Boolean {
            if (id.isEmpty()) return true
            if (id.length > MAX_OSC7501_ID_LENGTH) return false
            if (id.startsWith('/') || id.endsWith('/') || id.contains("//")) return false
            val segments = id.split('/')
            if (segments.isEmpty() || segments.size > MAX_OSC7501_ID_DEPTH) return false
            for (seg in segments) {
                if (seg.isEmpty() || seg.length > MAX_OSC7501_ID_SEGMENT_LENGTH) return false
                for (ch in seg) {
                    val valid = (ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') ||
                        ch == '_' || ch == '.' || ch == '+' || ch == '-'
                    if (!valid) return false
                }
            }
            return true
        }

        /**
         * Validates `app` for OSC 7501: plain name from `[A-Za-z0-9_.+-]`, length 1..32 chars.
         */
        fun isValidOsc7501App(app: String): Boolean {
            if (app.isEmpty() || app.length > MAX_OSC7501_APP_LENGTH) return false
            for (ch in app) {
                val valid = (ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') ||
                    ch == '_' || ch == '.' || ch == '+' || ch == '-'
                if (!valid) return false
            }
            return true
        }

        /**
         * Resolves inherited `app` from the nearest ancestor record in [tasks] (`id/sub/child` -> `id/sub` -> `id` -> `""`).
         */
        fun findAncestorApp(id: String, tasks: Map<String, Osc7501TaskStatus>): String? {
            if (id.isEmpty()) return null
            var currentId = id
            while (true) {
                val slashIdx = currentId.lastIndexOf('/')
                currentId = if (slashIdx >= 0) {
                    currentId.substring(0, slashIdx)
                } else {
                    ""
                }
                val ancestor = tasks[currentId]
                if (ancestor?.app != null) {
                    return ancestor.app
                }
                if (currentId.isEmpty()) break
            }
            return null
        }

        /**
         * Strict Base64 decoder with optional padding for OSC 7501 `title` and `msg`:
         * - Allows optional padding (`=`): 0, 1, or 2 '=' at end.
         * - Decodes to valid UTF-8.
         * - Rejects any control characters (`< 0x20` or `0x7F..0x9F`).
         * - Enforces [maxB64Len] and [maxDecodedChars] caps.
         * Returns null on any violation (discarding the report).
         */
        fun decodeOsc7501Base64(raw: String, maxB64Len: Int, maxDecodedChars: Int): String? {
            if (raw.length > maxB64Len) return null
            if (raw.isEmpty()) return ""
            var padCount = 0
            var seenPad = false
            for (i in raw.indices) {
                val ch = raw[i]
                if (ch == '=') {
                    seenPad = true
                    padCount++
                    if (padCount > 2) return null
                } else {
                    if (seenPad) return null
                    val isValidB64 = (ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') || ch == '+' || ch == '/'
                    if (!isValidB64) return null
                }
            }
            val normalized = when (raw.length % 4) {
                0 -> raw
                2 -> raw + "=="
                3 -> raw + "="
                else -> return null
            }
            return try {
                val bytes = Base64.getDecoder().decode(normalized)
                val decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                val decoded = decoder.decode(ByteBuffer.wrap(bytes)).toString()
                if (decoded.length > maxDecodedChars) return null
                for (ch in decoded) {
                    val code = ch.code
                    if (code < 0x20 || code in 0x7F..0x9F) {
                        return null
                    }
                }
                decoded
            } catch (_: Exception) {
                null
            }
        }

        /**
         * Strips C0/C1 control characters (`< 0x20`, `0x7F`, `0x80..0x9F`) and truncates to [maxLength].
         */
        fun sanitizeOscText(raw: String, maxLength: Int = MAX_OSC9_ARG_LENGTH): String {
            if (raw.isEmpty()) return ""
            val sb = StringBuilder(minOf(raw.length, maxLength))
            for (ch in raw) {
                val code = ch.code
                if (code < 0x20 || code == 0x7F || code in 0x80..0x9F) {
                    continue
                }
                sb.append(ch)
                if (sb.length >= maxLength) break
            }
            return sb.toString()
        }

        /**
         * Shared sanitization and length-capping rule for `OSC 0`, `OSC 2`, and `OSC 9;3` tab titles.
         * An empty result restores the tab's default title.
         */
        fun sanitizeTabTitle(raw: String, maxLength: Int = MAX_TAB_TITLE_LENGTH): String {
            return sanitizeOscText(raw, maxLength).trim()
        }

        /**
         * Validates that a `9;9;"path"` working directory looks like a POSIX (`/`, `~`, `.`) or
         * Windows (`C:\`, `C:/`, `\\server\share`) path.
         */
        fun isValidOsc9Path(path: String): Boolean {
            if (path.isBlank()) return false
            if (path.startsWith("/") || path.startsWith("~") || path.startsWith("./") || path.startsWith("../") || path == "." || path == "..") {
                return true
            }
            if (path.startsWith("\\\\")) {
                return path.length >= 3
            }
            if (path.length >= 2 && path[0].isLetter() && path[1] == ':') {
                return path.length == 2 || path[2] == '\\' || path[2] == '/'
            }
            return false
        }

        /**
         * Quote-aware `OSC 9` dispatcher and argument tokenizer:
         * 1. If the payload is `<N>` or `<N>;<args>` where `<N>` is an unquoted integer in `1..12`,
         *    returns [ParsedOsc9.ConEmuCommand].
         * 2. Anything else is treated as an iTerm2-style [ParsedOsc9.DesktopNotification].
         * 3. Arguments may be double-quoted; `;` inside double quotes stays inside its argument,
         *    surrounding quotes and control characters are stripped, and each argument is capped at [MAX_OSC9_ARG_LENGTH].
         */
        fun parseOsc9Payload(rawPayload: String): ParsedOsc9 {
            val trimmedLead = rawPayload.trimStart()
            var idx = 0
            while (idx < trimmedLead.length && trimmedLead[idx].isDigit()) {
                idx++
            }
            if (idx in 1..2) {
                var afterDigits = idx
                while (afterDigits < trimmedLead.length && (trimmedLead[afterDigits] == ' ' || trimmedLead[afterDigits] == '\t')) {
                    afterDigits++
                }
                val isEndOrSemi = afterDigits == trimmedLead.length || trimmedLead[afterDigits] == ';'
                if (isEndOrSemi) {
                    val cmdNum = trimmedLead.substring(0, idx).toIntOrNull()
                    if (cmdNum != null && cmdNum in 1..12) {
                        val args = if (afterDigits < trimmedLead.length && trimmedLead[afterDigits] == ';') {
                            parseQuotedSemicolonArgs(trimmedLead.substring(afterDigits + 1))
                        } else {
                            emptyList()
                        }
                        return ParsedOsc9.ConEmuCommand(subcommand = cmdNum, args = args)
                    }
                }
            }
            val unquoted = unquoteAndSanitizeArg(rawPayload)
            return ParsedOsc9.DesktopNotification(message = unquoted.trim())
        }

        /**
         * Splits [input] on `;` outside double quotes (`"`), unquotes each token, strips C0/C1
         * control characters, and caps each argument at [MAX_OSC9_ARG_LENGTH].
         */
        fun parseQuotedSemicolonArgs(input: String): List<String> {
            val result = ArrayList<String>(4)
            val current = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < input.length) {
                val c = input[i]
                when {
                    c == '"' -> {
                        if (inQuotes && i + 1 < input.length && input[i + 1] == '"') {
                            // Escaped double-quote `""` inside quoted string
                            current.append('"')
                            i += 2
                            continue
                        }
                        inQuotes = !inQuotes
                        current.append(c)
                    }
                    c == '\\' && inQuotes && i + 1 < input.length && input[i + 1] == '"' -> {
                        // Escaped `\"` inside quoted string
                        current.append('"')
                        i += 2
                        continue
                    }
                    c == ';' && !inQuotes -> {
                        result.add(unquoteAndSanitizeArg(current.toString()))
                        current.setLength(0)
                    }
                    else -> {
                        current.append(c)
                    }
                }
                i++
            }
            result.add(unquoteAndSanitizeArg(current.toString()))
            return result
        }

        private fun unquoteAndSanitizeArg(rawArg: String): String {
            val trimmed = rawArg.trim()
            val unquoted = if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
                trimmed.substring(1, trimmed.length - 1)
            } else {
                trimmed
            }
            return sanitizeOscText(unquoted, MAX_OSC9_ARG_LENGTH)
        }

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

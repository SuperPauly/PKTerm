package com.example.data.agents

import com.example.data.ssh.SessionManager
import com.example.data.ssh.SessionTab
import com.example.kitty.Osc3008ContextEntry
import com.example.kitty.Osc7501State
import com.example.kitty.Osc7501TaskStatus
import com.example.kitty.OscSessionSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AgentRecordSource {
    OSC_7501,
    OSC_3008_FALLBACK
}

/**
 * Unified ADE Agent record combining OSC 7501 Program Status, OSC 3008 Hierarchical Contexts,
 * OSC 7 / 9;9 working directory, OSC 133 semantic command/exit status, and OSC 21337 status bar text.
 */
data class AgentRecord(
    val tabId: String,
    val tabTitle: String,
    val hostId: String = "local",
    val hostLabel: String = "Local Session",
    val id: String,
    val parentId: String? = null,
    val depth: Int = 0,
    val state: Osc7501State = Osc7501State.IDLE,
    val kind: String? = null,
    val progress: Int? = null,
    val app: String = "agent",
    val title: String = "",
    val message: String? = null,
    val cwd: String? = null,
    val lastCommand: String? = null,
    val lastExitCode: Int? = null,
    val status21337: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val seen: Boolean = false,
    val source: AgentRecordSource = AgentRecordSource.OSC_7501
) {
    val compositeKey: String
        get() = "$tabId::$id"

    val isAttentionNeeded: Boolean
        get() = state == Osc7501State.BLOCKED ||
            (state == Osc7501State.ERROR && !seen) ||
            (state == Osc7501State.DONE && !seen)

    /**
     * Priority rank for sorting:
     * `blocked` (0) > unseen `error` (1) > unseen `done` (2) > `working` (3) > `idle` (4) > seen `error` (5) > seen `done` (6)
     */
    val priorityRank: Int
        get() = when {
            state == Osc7501State.BLOCKED -> 0
            state == Osc7501State.ERROR && !seen -> 1
            state == Osc7501State.DONE && !seen -> 2
            state == Osc7501State.WORKING -> 3
            state == Osc7501State.IDLE -> 4
            state == Osc7501State.ERROR && seen -> 5
            state == Osc7501State.DONE && seen -> 6
            else -> 7
        }
}

/**
 * Hierarchical node wrapping an [AgentRecord] and its nested sub-agents (e.g. `claude` -> `claude/sub-1`).
 */
data class AgentTreeNode(
    val record: AgentRecord,
    val children: List<AgentTreeNode> = emptyList()
)

/**
 * Cross-tab repository for Agentic Development Environment (ADE) state.
 * Maintains a reactive [StateFlow] of [AgentRecord] items across all open [SessionTab]s
 * without requiring a live Compose Canvas.
 */
class AgentRepository {
    private val _agents = MutableStateFlow<List<AgentRecord>>(emptyList())
    val agents: StateFlow<List<AgentRecord>> = _agents.asStateFlow()

    /**
     * Refreshes the repository from the given list of [SessionTab]s.
     */
    fun syncFromTabs(tabs: List<SessionTab>): List<AgentRecord> {
        val merged = buildCrossTabRecords(tabs)
        _agents.value = merged
        return merged
    }

    /**
     * Updates the repository directly from pre-built [AgentRecord]s (useful for headless / unit test flows).
     */
    fun setRecords(records: List<AgentRecord>) {
        _agents.value = sortAgentRecords(records)
    }

    companion object {
        val shared: AgentRepository by lazy { AgentRepository() }

        /**
         * Comparator ordering `blocked` > unseen `error` > unseen `done` > `working` > `idle`,
         * then by most recently updated descending.
         */
        val PRIORITY_COMPARATOR: Comparator<AgentRecord> =
            compareBy<AgentRecord> { it.priorityRank }
                .thenByDescending { it.updatedAtMs }
                .thenBy { it.tabId }
                .thenBy { it.id }

        fun sortAgentRecords(records: List<AgentRecord>): List<AgentRecord> {
            return records.sortedWith(PRIORITY_COMPARATOR)
        }

        /**
         * Extracts the immediate parent ID for a slash-delimited hierarchical task ID.
         * Example: `"claude/sub-1"` -> `"claude"`, `"claude/sub-1/worker"` -> `"claude/sub-1"`, `"claude"` -> `null`.
         */
        fun resolveParentId(id: String): String? {
            val clean = id.trim('/')
            val lastSlash = clean.lastIndexOf('/')
            return if (lastSlash > 0) clean.substring(0, lastSlash) else null
        }

        fun resolveDepth(id: String): Int {
            val clean = id.trim('/')
            if (clean.isEmpty()) return 0
            return clean.count { it == '/' }
        }

        /**
         * Resolves the `app` name for [id] by checking the task itself, then walking slash-delimited
         * ancestors (`claude/sub-1` -> `claude`), then falling back to default `"agent"`.
         */
        fun resolveInheritedApp(
            id: String,
            explicitApp: String?,
            tasks: Map<String, Osc7501TaskStatus>,
            fallbackApp: String = "agent"
        ): String {
            if (!explicitApp.isNullOrBlank()) return explicitApp
            var cursor = resolveParentId(id)
            while (cursor != null) {
                val parentApp = tasks[cursor]?.app
                if (!parentApp.isNullOrBlank()) return parentApp
                cursor = resolveParentId(cursor)
            }
            // If no ancestor had an explicit app, use the root segment of a hierarchical id if present
            val rootSegment = id.trim('/').substringBefore('/', "")
            if (rootSegment.isNotBlank() && id.contains('/')) {
                return rootSegment
            }
            return fallbackApp
        }

        /**
         * Builds all [AgentRecord]s for a single tab's [OscSessionSnapshot].
         * - Primary source: `OSC 7501` (`snapshot.tasks7501`), synthesizing missing ancestor nodes
         *   when a sub-agent (e.g. `claude/sub-1`) reports before or without a root `claude` entry.
         * - Fallback source: `OSC 3008` (`snapshot.contextStack3008`) when `tasks7501` is empty.
         */
        fun buildRecordsForSnapshot(
            tabId: String,
            tabTitle: String,
            hostId: String = "local",
            hostLabel: String = "Local Session",
            snapshot: OscSessionSnapshot
        ): List<AgentRecord> {
            val lastBlock = snapshot.commandBlocks.lastOrNull()
            val lastCommand = lastBlock?.cmdline
            val lastExitCode = snapshot.prompt133.lastExitCode ?: lastBlock?.exitCode
            val cwd = snapshot.currentDir1337 ?: snapshot.currentContext3008?.cwd
            val status21337Text = listOfNotNull(
                snapshot.status21337.status?.takeIf { it.isNotBlank() },
                snapshot.status21337.detail?.takeIf { it.isNotBlank() }
            ).joinToString(" — ").takeIf { it.isNotBlank() }

            if (snapshot.tasks7501.isNotEmpty()) {
                val allTasks = LinkedHashMap<String, Osc7501TaskStatus>()
                // Ensure ancestor nodes exist if a child like "claude/sub-1" was emitted directly
                for ((rawId, task) in snapshot.tasks7501) {
                    val effectiveId = rawId.ifBlank { "default" }
                    val segments = effectiveId.trim('/').split('/').filter { it.isNotEmpty() }
                    if (segments.size > 1) {
                        var prefix = ""
                        for (i in 0 until segments.size - 1) {
                            prefix = if (prefix.isEmpty()) segments[i] else "$prefix/${segments[i]}"
                            if (!snapshot.tasks7501.containsKey(prefix) && !allTasks.containsKey(prefix)) {
                                allTasks[prefix] = Osc7501TaskStatus(
                                    id = prefix,
                                    state = task.state,
                                    app = task.app ?: segments.first(),
                                    title = segments[i],
                                    updatedAtMs = task.updatedAtMs,
                                    seen = task.seen
                                )
                            }
                        }
                    }
                    allTasks[effectiveId] = task.copy(id = effectiveId)
                }

                return allTasks.values.map { task ->
                    val effectiveId = task.id.ifBlank { "default" }
                    val parentId = resolveParentId(effectiveId)
                    val depth = resolveDepth(effectiveId)
                    val resolvedApp = resolveInheritedApp(
                        id = effectiveId,
                        explicitApp = task.app,
                        tasks = allTasks,
                        fallbackApp = snapshot.currentContext3008?.comm ?: "agent"
                    )
                    val resolvedTitle = task.title?.takeIf { it.isNotBlank() }
                        ?: effectiveId.substringAfterLast('/').ifBlank { resolvedApp }

                    AgentRecord(
                        tabId = tabId,
                        tabTitle = tabTitle,
                        hostId = hostId,
                        hostLabel = hostLabel,
                        id = effectiveId,
                        parentId = parentId,
                        depth = depth,
                        state = task.state,
                        kind = task.kind,
                        progress = task.progress,
                        app = resolvedApp,
                        title = resolvedTitle,
                        message = task.message,
                        cwd = cwd,
                        lastCommand = lastCommand,
                        lastExitCode = lastExitCode,
                        status21337 = status21337Text,
                        updatedAtMs = task.updatedAtMs,
                        seen = task.seen,
                        source = AgentRecordSource.OSC_7501
                    )
                }
            }

            // Fallback: build hierarchical agent/context records from OSC 3008 context stack when 7501 is absent
            if (snapshot.contextStack3008.isNotEmpty()) {
                return buildRecordsFromOsc3008Stack(
                    tabId = tabId,
                    tabTitle = tabTitle,
                    hostId = hostId,
                    hostLabel = hostLabel,
                    stack = snapshot.contextStack3008,
                    fallbackCwd = cwd,
                    fallbackLastCommand = lastCommand,
                    fallbackExitCode = lastExitCode,
                    status21337 = status21337Text
                )
            }

            return emptyList()
        }

        private fun buildRecordsFromOsc3008Stack(
            tabId: String,
            tabTitle: String,
            hostId: String,
            hostLabel: String,
            stack: List<Osc3008ContextEntry>,
            fallbackCwd: String?,
            fallbackLastCommand: String?,
            fallbackExitCode: Int?,
            status21337: String?
        ): List<AgentRecord> {
            val result = ArrayList<AgentRecord>(stack.size)
            var pathAcc = ""
            for ((index, ctx) in stack.withIndex()) {
                val segment = ctx.id.ifBlank { "${ctx.type}-$index" }.replace('/', '_')
                val parentPath = pathAcc.takeIf { it.isNotEmpty() }
                pathAcc = if (pathAcc.isEmpty()) segment else "$pathAcc/$segment"
                val inferredState = when {
                    ctx.exitCode != null && ctx.exitCode != "0" -> Osc7501State.ERROR
                    ctx.type.equals("command", ignoreCase = true) ||
                        ctx.type.equals("app", ignoreCase = true) ||
                        ctx.type.equals("subcontext", ignoreCase = true) -> Osc7501State.WORKING
                    else -> Osc7501State.IDLE
                }
                val appName = ctx.comm?.takeIf { it.isNotBlank() } ?: ctx.type
                val title = ctx.comm?.takeIf { it.isNotBlank() } ?: "${ctx.type} (${ctx.id})"
                result.add(
                    AgentRecord(
                        tabId = tabId,
                        tabTitle = tabTitle,
                        hostId = hostId,
                        hostLabel = hostLabel,
                        id = pathAcc,
                        parentId = parentPath,
                        depth = index,
                        state = inferredState,
                        kind = ctx.type,
                        progress = null,
                        app = appName,
                        title = title,
                        message = ctx.status,
                        cwd = ctx.cwd ?: fallbackCwd,
                        lastCommand = ctx.comm ?: fallbackLastCommand,
                        lastExitCode = ctx.exitCode?.toIntOrNull() ?: fallbackExitCode,
                        status21337 = status21337,
                        updatedAtMs = ctx.startedAtMs,
                        seen = false,
                        source = AgentRecordSource.OSC_3008_FALLBACK
                    )
                )
            }
            return result
        }

        fun buildCrossTabRecords(tabs: List<SessionTab>): List<AgentRecord> {
            val all = ArrayList<AgentRecord>()
            for (tab in tabs) {
                val hostId = tab.host?.id ?: "local"
                val hostLabel = tab.host?.label?.ifBlank { tab.host.host } ?: tab.title
                val snapshot = tab.buffer.oscState.snapshot.value
                all.addAll(
                    buildRecordsForSnapshot(
                        tabId = tab.id,
                        tabTitle = tab.title,
                        hostId = hostId,
                        hostLabel = hostLabel,
                        snapshot = snapshot
                    )
                )
            }
            return sortAgentRecords(all)
        }

        /**
         * Organizes flat [AgentRecord]s into a parent-child forest keyed by `(tabId, id)`.
         */
        fun buildHierarchyTree(records: List<AgentRecord>): List<AgentTreeNode> {
            val byKey = records.associateBy { "${it.tabId}::${it.id}" }
            val childrenMap = LinkedHashMap<String, MutableList<AgentRecord>>()
            val roots = ArrayList<AgentRecord>()

            for (record in records) {
                val parentId = record.parentId
                val parentKey = if (parentId != null) "${record.tabId}::$parentId" else null
                if (parentKey != null && byKey.containsKey(parentKey)) {
                    childrenMap.getOrPut(parentKey) { ArrayList() }.add(record)
                } else {
                    roots.add(record)
                }
            }

            fun toNode(rec: AgentRecord): AgentTreeNode {
                val key = "${rec.tabId}::${rec.id}"
                val childRecords = childrenMap[key].orEmpty().sortedWith(PRIORITY_COMPARATOR)
                return AgentTreeNode(
                    record = rec,
                    children = childRecords.map { toNode(it) }
                )
            }

            return roots.sortedWith(PRIORITY_COMPARATOR).map { toNode(it) }
        }

        /**
         * Sends an explicit approval (`y\r` by default) to the specific session owning `(tabId, agentId)`
         * and marks its OSC 7501 task as seen.
         */
        fun approveAgent(
            sessionManager: SessionManager,
            tabId: String,
            agentId: String,
            approvalPayload: String = "y\r"
        ): Boolean {
            return dispatchToSession(sessionManager, tabId, agentId, approvalPayload)
        }

        /**
         * Sends an explicit denial (`n\r` by default) to the specific session owning `(tabId, agentId)`
         * and marks its OSC 7501 task as seen.
         */
        fun denyAgent(
            sessionManager: SessionManager,
            tabId: String,
            agentId: String,
            denialPayload: String = "n\r"
        ): Boolean {
            return dispatchToSession(sessionManager, tabId, agentId, denialPayload)
        }

        /**
         * Sends a single-line or multi-line reply to the specific session owning `(tabId, agentId)`.
         */
        fun replyToAgent(
            sessionManager: SessionManager,
            tabId: String,
            agentId: String,
            replyText: String
        ): Boolean {
            val trimmed = replyText.trimEnd('\r', '\n')
            if (trimmed.isEmpty()) return false
            val payload = if (trimmed.contains('\n')) {
                val sanitized = trimmed.replace("\u001b[201~", "")
                "\u001b[200~$sanitized\u001b[201~\r"
            } else {
                "$trimmed\r"
            }
            return dispatchToSession(sessionManager, tabId, agentId, payload)
        }

        /**
         * Sends Ctrl+C (`\u0003`) to interrupt the running agent in [tabId].
         */
        fun interruptAgent(
            sessionManager: SessionManager,
            tabId: String,
            agentId: String
        ): Boolean {
            return dispatchToSession(sessionManager, tabId, agentId, "\u0003")
        }

        private fun dispatchToSession(
            sessionManager: SessionManager,
            tabId: String,
            agentId: String,
            payload: String
        ): Boolean {
            val tab = sessionManager.tabs.value.find { it.id == tabId } ?: return false
            tab.buffer.recordUserInput()
            tab.buffer.oscState.markTasks7501Seen()
            val bytes = payload.toByteArray(Charsets.UTF_8)
            if (tab.sshClient != null) {
                tab.sshClient?.sendBytes(bytes)
            } else {
                tab.stdinFlow.emitBytes(bytes, normalizeNewlinesToCr = false)
            }
            return true
        }
    }
}

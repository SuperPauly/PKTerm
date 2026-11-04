package com.example.ui.review

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SessionTab
import kotlinx.coroutines.launch

data class GitStatusEntry(
    val indexStatus: Char,
    val workTreeStatus: Char,
    val path: String,
    val originalPath: String? = null
) {
    val isUntracked: Boolean
        get() = indexStatus == '?' && workTreeStatus == '?'

    val isStaged: Boolean
        get() = indexStatus != ' ' && indexStatus != '?'

    val isModifiedInWorkTree: Boolean
        get() = workTreeStatus != ' ' && workTreeStatus != '?'

    val statusCode: String
        get() = "${indexStatus}$workTreeStatus".trim().ifEmpty { "M" }
}

enum class DiffLineType {
    CONTEXT,
    ADDITION,
    DELETION
}

data class GitDiffLine(
    val type: DiffLineType,
    val content: String,
    val oldLineNumber: Int? = null,
    val newLineNumber: Int? = null
)

data class GitDiffHunk(
    val header: String,
    val oldStart: Int,
    val oldCount: Int,
    val newStart: Int,
    val newCount: Int,
    val lines: List<GitDiffLine>
)

data class GitDiffFile(
    val oldPath: String,
    val newPath: String,
    val hunks: List<GitDiffHunk>
) {
    val displayPath: String
        get() = newPath.removePrefix("b/").ifBlank { oldPath.removePrefix("a/") }

    val additionsCount: Int
        get() = hunks.sumOf { h -> h.lines.count { it.type == DiffLineType.ADDITION } }

    val deletionsCount: Int
        get() = hunks.sumOf { h -> h.lines.count { it.type == DiffLineType.DELETION } }
}

/**
 * Pure parser for `git status --porcelain=v1` and unified `git diff` output.
 */
object GitReviewParser {
    private val HUNK_HEADER_REGEX =
        Regex("""^@@\s+-(\d+)(?:,(\d+))?\s+\+(\d+)(?:,(\d+))?\s+@@(.*)$""")

    /**
     * Parses `git status --porcelain=v1` output into structured [GitStatusEntry] items.
     */
    fun parsePorcelainStatus(rawOutput: String): List<GitStatusEntry> {
        if (rawOutput.isBlank()) return emptyList()
        val entries = ArrayList<GitStatusEntry>()
        for (rawLine in rawOutput.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            if (line.length < 3) continue
            val x = line[0]
            val y = line[1]
            if (line[2] != ' ') continue
            val rest = line.substring(3).trim()
            if (rest.isEmpty()) continue

            if ((x == 'R' || x == 'C' || y == 'R' || y == 'C') && rest.contains(" -> ")) {
                val parts = rest.split(" -> ", limit = 2)
                entries.add(
                    GitStatusEntry(
                        indexStatus = x,
                        workTreeStatus = y,
                        path = parts[1].trim().removeSurrounding("\""),
                        originalPath = parts[0].trim().removeSurrounding("\"")
                    )
                )
            } else {
                entries.add(
                    GitStatusEntry(
                        indexStatus = x,
                        workTreeStatus = y,
                        path = rest.removeSurrounding("\"")
                    )
                )
            }
        }
        return entries
    }

    /**
     * Parses unified `git diff` output into structured [GitDiffFile]s and [GitDiffHunk]s.
     */
    fun parseUnifiedDiff(rawDiff: String): List<GitDiffFile> {
        if (rawDiff.isBlank()) return emptyList()
        val files = ArrayList<GitDiffFile>()
        var currentOldPath = ""
        var currentNewPath = ""
        var currentHunks = ArrayList<GitDiffHunk>()

        var activeHunkHeader: String? = null
        var activeOldStart = 0
        var activeOldCount = 0
        var activeNewStart = 0
        var activeNewCount = 0
        var curOldLine = 0
        var curNewLine = 0
        var activeLines = ArrayList<GitDiffLine>()

        fun flushHunk() {
            val hdr = activeHunkHeader ?: return
            currentHunks.add(
                GitDiffHunk(
                    header = hdr,
                    oldStart = activeOldStart,
                    oldCount = activeOldCount,
                    newStart = activeNewStart,
                    newCount = activeNewCount,
                    lines = activeLines.toList()
                )
            )
            activeHunkHeader = null
            activeLines = ArrayList()
        }

        fun flushFile() {
            flushHunk()
            if (currentOldPath.isNotEmpty() || currentNewPath.isNotEmpty() || currentHunks.isNotEmpty()) {
                files.add(
                    GitDiffFile(
                        oldPath = currentOldPath,
                        newPath = currentNewPath,
                        hunks = currentHunks.toList()
                    )
                )
            }
            currentOldPath = ""
            currentNewPath = ""
            currentHunks = ArrayList()
        }

        for (rawLine in rawDiff.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            when {
                line.startsWith("diff --git ") -> {
                    flushFile()
                    val tokens = line.removePrefix("diff --git ").trim().split(' ')
                    if (tokens.size >= 2) {
                        currentOldPath = tokens[0]
                        currentNewPath = tokens[1]
                    }
                }
                line.startsWith("--- ") && activeHunkHeader == null -> {
                    currentOldPath = line.removePrefix("--- ").trim()
                }
                line.startsWith("+++ ") && activeHunkHeader == null -> {
                    currentNewPath = line.removePrefix("+++ ").trim()
                }
                line.startsWith("@@ ") -> {
                    flushHunk()
                    val match = HUNK_HEADER_REGEX.find(line)
                    if (match != null) {
                        activeOldStart = match.groupValues[1].toIntOrNull() ?: 1
                        activeOldCount = match.groupValues[2].toIntOrNull() ?: 1
                        activeNewStart = match.groupValues[3].toIntOrNull() ?: 1
                        activeNewCount = match.groupValues[4].toIntOrNull() ?: 1
                        activeHunkHeader = line
                        curOldLine = activeOldStart
                        curNewLine = activeNewStart
                    }
                }
                activeHunkHeader != null -> {
                    when {
                        line.startsWith("+") -> {
                            activeLines.add(
                                GitDiffLine(
                                    type = DiffLineType.ADDITION,
                                    content = line.substring(1),
                                    oldLineNumber = null,
                                    newLineNumber = curNewLine++
                                )
                            )
                        }
                        line.startsWith("-") -> {
                            activeLines.add(
                                GitDiffLine(
                                    type = DiffLineType.DELETION,
                                    content = line.substring(1),
                                    oldLineNumber = curOldLine++,
                                    newLineNumber = null
                                )
                            )
                        }
                        line.startsWith(" ") -> {
                            activeLines.add(
                                GitDiffLine(
                                    type = DiffLineType.CONTEXT,
                                    content = line.substring(1),
                                    oldLineNumber = curOldLine++,
                                    newLineNumber = curNewLine++
                                )
                            )
                        }
                        line.startsWith("\\ No newline") -> {
                            // Ignore marker
                        }
                    }
                }
            }
        }
        flushFile()
        return files
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitReviewSheet(
    sessionManager: SessionManager,
    activeTab: SessionTab,
    onOpenInCodeEditor: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val cwd = activeTab.buffer.oscState.snapshot.value.currentDir1337
        ?: activeTab.buffer.oscState.snapshot.value.currentContext3008?.cwd

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var statusEntries by remember { mutableStateOf<List<GitStatusEntry>>(emptyList()) }
    var diffFiles by remember { mutableStateOf<List<GitDiffFile>>(emptyList()) }

    fun refreshGitState() {
        val host = activeTab.host
        if (host == null) {
            errorMessage = "Connect to an SSH host to inspect remote git status and unified diffs."
            return
        }
        isLoading = true
        errorMessage = null
        scope.launch {
            try {
                val cdPrefix = if (!cwd.isNullOrBlank()) {
                    val escaped = cwd.replace("'", "'\\''")
                    "cd '$escaped' 2>/dev/null && "
                } else {
                    ""
                }
                val statusResult = sessionManager.executeRemoteCommand(
                    host = host,
                    command = "${cdPrefix}git status --porcelain=v1"
                )
                val diffResult = sessionManager.executeRemoteCommand(
                    host = host,
                    command = "${cdPrefix}git diff HEAD"
                )
                statusEntries = GitReviewParser.parsePorcelainStatus(statusResult.stdout)
                diffFiles = GitReviewParser.parseUnifiedDiff(diffResult.stdout)
                if (!statusResult.isSuccess && statusEntries.isEmpty()) {
                    errorMessage = statusResult.stderr.ifBlank { "Not a git repository or git command unavailable." }
                }
            } catch (e: Exception) {
                errorMessage = e.message ?: "Failed to fetch git review state."
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(activeTab.id, cwd) {
        refreshGitState()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0F172A),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text(
                        text = "Git Review Surface",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = buildString {
                            append(activeTab.title)
                            if (!cwd.isNullOrBlank()) append(" • $cwd")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF38BDF8),
                        fontFamily = FontFamily.Monospace
                    )
                }
                IconButton(
                    onClick = { refreshGitState() },
                    modifier = Modifier.testTag("git_review_refresh_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh Git Status", tint = Color.White)
                }
            }

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Color(0xFF38BDF8))
                }
            } else if (errorMessage != null) {
                Surface(
                    color = Color(0xFF1E293B),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = errorMessage ?: "",
                            color = Color(0xFFF87171),
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedButton(
                            onClick = { onOpenInCodeEditor(cwd ?: ".") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Code Editor")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .testTag("git_review_list"),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Text(
                            text = "Working Tree Status (${statusEntries.size} files)",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF94A3B8),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (statusEntries.isEmpty()) {
                        item {
                            Text(
                                text = "Working tree clean — no uncommitted changes.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF10B981)
                            )
                        }
                    } else {
                        items(statusEntries, key = { "status_${it.path}" }) { entry ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Surface(
                                            color = when {
                                                entry.isUntracked -> Color(0xFFF59E0B).copy(alpha = 0.2f)
                                                entry.isStaged -> Color(0xFF10B981).copy(alpha = 0.2f)
                                                else -> Color(0xFF38BDF8).copy(alpha = 0.2f)
                                            },
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = entry.statusCode,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Text(
                                            text = entry.path,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            val resolvedPath = if (!cwd.isNullOrBlank() && !entry.path.startsWith("/")) {
                                                "${cwd.trimEnd('/')}/${entry.path}"
                                            } else {
                                                entry.path
                                            }
                                            onOpenInCodeEditor(resolvedPath)
                                            onDismiss()
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("git_open_editor_${entry.path}")
                                    ) {
                                        Icon(
                                            Icons.Default.Edit,
                                            contentDescription = "Open in Editor",
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Edit", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    if (diffFiles.isNotEmpty()) {
                        item {
                            Text(
                                text = "Unified Diff Hunks (${diffFiles.size} files)",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF94A3B8),
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(diffFiles, key = { "diff_${it.displayPath}" }) { file ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = file.displayPath,
                                            color = Color.White,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "+${file.additionsCount} / -${file.deletionsCount}",
                                            color = Color(0xFF38BDF8),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        )
                                    }
                                    file.hunks.forEach { hunk ->
                                        Text(
                                            text = hunk.header,
                                            color = Color(0xFF94A3B8),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        )
                                        hunk.lines.take(24).forEach { diffLine ->
                                            val bg = when (diffLine.type) {
                                                DiffLineType.ADDITION -> Color(0xFF064E3B).copy(alpha = 0.6f)
                                                DiffLineType.DELETION -> Color(0xFF7F1D1D).copy(alpha = 0.6f)
                                                DiffLineType.CONTEXT -> Color.Transparent
                                            }
                                            val prefix = when (diffLine.type) {
                                                DiffLineType.ADDITION -> "+"
                                                DiffLineType.DELETION -> "-"
                                                DiffLineType.CONTEXT -> " "
                                            }
                                            Text(
                                                text = "$prefix${diffLine.content}",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                color = Color(0xFFE2E8F0),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(bg)
                                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

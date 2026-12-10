package com.example.feature.gitreview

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
    fun parsePorcelainStatus(rawOutput: String): List<GitStatusEntry> =
        rawOutput.lineSequence().mapNotNull(::parseStatusLine).toList()

    private fun parseStatusLine(line: String): GitStatusEntry? {
        val path = statusPath(line) ?: return null
        val renamed = line[0] in "RC" || line[1] in "RC"
        val parts = if (renamed) path.split(" -> ", limit = 2) else listOf(path)
        return GitStatusEntry(
            indexStatus = line[0],
            workTreeStatus = line[1],
            path = parts.last().trim().removeSurrounding("\""),
            originalPath = parts.first().takeIf { parts.size == 2 }?.trim()?.removeSurrounding("\""),
        )
    }

    private const val STATUS_PREFIX_LENGTH = 3

    private fun statusPath(line: String): String? =
        line.takeIf { it.length >= STATUS_PREFIX_LENGTH && it[2] == ' ' }
            ?.substring(STATUS_PREFIX_LENGTH)?.trim()?.takeUnless(String::isEmpty)

    /**
     * Parses unified `git diff` output into structured [GitDiffFile]s and [GitDiffHunk]s.
     */
    fun parseUnifiedDiff(rawDiff: String): List<GitDiffFile> {
        val files = ArrayList<GitDiffFile>()
        var currentOldPath = ""
        var currentNewPath = ""
        var currentHunks = ArrayList<GitDiffHunk>()

        var activeHunk: PendingHunk? = null

        fun flushHunk() {
            activeHunk?.finish()?.let { currentHunks += it }
            activeHunk = null
        }

        fun flushFile() {
            flushHunk()
            if (hasDiffFile(currentOldPath, currentNewPath, currentHunks)) {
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
                line.startsWith("--- ") && activeHunk == null -> {
                    currentOldPath = line.removePrefix("--- ").trim()
                }
                line.startsWith("+++ ") && activeHunk == null -> {
                    currentNewPath = line.removePrefix("+++ ").trim()
                }
                line.startsWith("@@ ") -> {
                    flushHunk()
                    activeHunk = HUNK_HEADER_REGEX.find(line)?.let { PendingHunk(line, it.destructured) }
                }
                else -> activeHunk?.append(line)
            }
        }
        flushFile()
        return files
    }

    private fun hasDiffFile(oldPath: String, newPath: String, hunks: List<GitDiffHunk>): Boolean =
        oldPath.isNotEmpty() || newPath.isNotEmpty() || hunks.isNotEmpty()

    private class PendingHunk(private val header: String, groups: MatchResult.Destructured) {
        private val oldStart = groups.component1().toIntOrNull() ?: 1
        private val oldCount = groups.component2().toIntOrNull() ?: 1
        private val newStart = groups.component3().toIntOrNull() ?: 1
        private val newCount = groups.component4().toIntOrNull() ?: 1
        private var oldLine = oldStart
        private var newLine = newStart
        private val lines = mutableListOf<GitDiffLine>()

        fun append(line: String) {
            val content = line.drop(1)
            val entry = when (line.firstOrNull()) {
                '+' -> GitDiffLine(DiffLineType.ADDITION, content, null, newLine++)
                '-' -> GitDiffLine(DiffLineType.DELETION, content, oldLine++, null)
                ' ' -> GitDiffLine(DiffLineType.CONTEXT, content, oldLine++, newLine++)
                else -> return
            }
            lines += entry
        }

        fun finish() = GitDiffHunk(header, oldStart, oldCount, newStart, newCount, lines.toList())
    }
}

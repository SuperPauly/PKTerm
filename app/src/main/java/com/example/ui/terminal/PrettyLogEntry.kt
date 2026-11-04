package com.example.ui.terminal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.example.data.ssh.TranscriptEntry
import java.util.Locale
import java.util.regex.Pattern

/**
 * Log severity and semantic categories for pretty-printed terminal transcript logging.
 */
enum class LogCategory(
    val displayName: String,
    val badgeLabel: String,
    val badgeColor: Color,
    val badgeBackground: Color,
    val rowBackground: Color
) {
    ALL(
        displayName = "All",
        badgeLabel = "ALL",
        badgeColor = Color(0xFF94A3B8),
        badgeBackground = Color(0x22334155),
        rowBackground = Color.Transparent
    ),
    ERROR(
        displayName = "Errors",
        badgeLabel = "ERR",
        badgeColor = Color(0xFFEF4444),
        badgeBackground = Color(0x33EF4444),
        rowBackground = Color(0x1AEF4444)
    ),
    WARN(
        displayName = "Warnings",
        badgeLabel = "WARN",
        badgeColor = Color(0xFFF59E0B),
        badgeBackground = Color(0x33F59E0B),
        rowBackground = Color(0x14F59E0B)
    ),
    AI_AGENT(
        displayName = "Agent & AI",
        badgeLabel = "AI",
        badgeColor = Color(0xFFA855F7),
        badgeBackground = Color(0x33A855F7),
        rowBackground = Color(0x12A855F7)
    ),
    COMMAND(
        displayName = "Commands",
        badgeLabel = "CMD",
        badgeColor = Color(0xFF06B6D4),
        badgeBackground = Color(0x3306B6D4),
        rowBackground = Color(0x1006B6D4)
    ),
    METRICS(
        displayName = "Metrics",
        badgeLabel = "STAT",
        badgeColor = Color(0xFF10B981),
        badgeBackground = Color(0x3310B981),
        rowBackground = Color(0x1010B981)
    ),
    OUTPUT(
        displayName = "Output",
        badgeLabel = "LOG",
        badgeColor = Color(0xFF64748B),
        badgeBackground = Color(0x22475569),
        rowBackground = Color.Transparent
    )
}

/**
 * Structured model representing a concise, pretty-printed, colorized log item.
 */
data class PrettyLogItem(
    val index: Int,
    val rawEntry: TranscriptEntry,
    val category: LogCategory,
    val cleanedText: String,
    val httpStatus: String? = null,
    val modelTag: String? = null,
    val durationOrMetric: String? = null,
    val isProgressArtifact: Boolean = false
)

object LogPrettyPrinter {

    private val HTTP_ERROR_PATTERN = Pattern.compile("(?i)(HTTP|Status)\\s+(\\d{3})")
    private val MODEL_PATTERN = Pattern.compile(
        "(?i)(oneprovider/[\\w.-]+|gpt-[\\w.-]+|claude-[\\w.-]+|gemini-[\\w.-]+)"
    )
    private val DURATION_METRIC_PATTERN = Pattern.compile(
        "(?i)(\\d+[mh]\\s*\\d*s?|\\d+\\.?\\d*\\s*s|\\d+\\s*ms|TTFT\\s*\\d+\\.?\\d*s?|AVG\\s*\\d+|\\d+\\s*TPS)"
    )
    private val TOOL_COMMAND_PATTERN = Pattern.compile(
        "^\\s*\\+\\s*\\d+\\s*(commands?|tools?|edits?|thoughts?|reads?)",
        Pattern.CASE_INSENSITIVE
    )

    /**
     * Parses a raw TranscriptEntry into a structured, categorized PrettyLogItem.
     */
    fun parse(index: Int, entry: TranscriptEntry): PrettyLogItem {
        var text = entry.text

        // Clean leading box-drawing or vertical divider artifacts produced by terminal TUIs (like '█   ' or '|   ')
        val isProgressBlock = text.trim().matches(Regex("^[█▓▒░#=\\-_]{4,}$"))
        if (isProgressBlock) {
            return PrettyLogItem(
                index = index,
                rawEntry = entry,
                category = LogCategory.METRICS,
                cleanedText = "─── Progress / Divider [${text.trim().take(12)}] ───",
                isProgressArtifact = true
            )
        }

        // Clean leading '█', '│', '|' from TUI margin gutters
        val trimmedGutter = text.replaceFirst(Regex("^\\s*[█│|]+\\s*"), "")
        if (trimmedGutter.isNotEmpty()) {
            text = trimmedGutter
        }

        val lower = text.lowercase(Locale.ROOT)

        // Extract metadata badges
        var httpStatus: String? = null
        val httpMatcher = HTTP_ERROR_PATTERN.matcher(text)
        if (httpMatcher.find()) {
            httpStatus = httpMatcher.group(0)
        }

        var modelTag: String? = null
        val modelMatcher = MODEL_PATTERN.matcher(text)
        if (modelMatcher.find()) {
            modelTag = modelMatcher.group(0)
        }

        var durationOrMetric: String? = null
        val durationMatcher = DURATION_METRIC_PATTERN.matcher(text)
        if (durationMatcher.find()) {
            durationOrMetric = durationMatcher.group(0)
        }

        // Classify Category
        val category = when {
            httpStatus != null && (httpStatus.contains("50") || httpStatus.contains("40")) -> LogCategory.ERROR
            lower.contains("error:") || lower.contains("failed with") || lower.contains("exception") ||
                lower.contains("fatal:") || lower.contains("panic:") || lower.contains("failure") ||
                lower.contains("syntaxerror") || lower.contains("provider request failed") -> LogCategory.ERROR

            lower.contains("warn:") || lower.contains("warning:") || lower.contains("deprecated") ||
                lower.contains("caution") || lower.contains("timeout") || lower.contains("retrying") -> LogCategory.WARN

            TOOL_COMMAND_PATTERN.matcher(text).find() || lower.contains("commands,") || lower.contains("tools,") ||
                lower.contains("thoughts,") || lower.startsWith("switched model") || lower.contains("branch ai is active") ||
                lower.startsWith("ai isn't") || lower.contains("prompt") || lower.contains("agent") -> LogCategory.AI_AGENT

            lower.startsWith("build ·") || lower.contains("tps") || lower.contains("ttft") ||
                lower.contains("ctrl+p commands") || (durationOrMetric != null && lower.contains("build")) -> LogCategory.METRICS

            text.startsWith("$ ") || text.startsWith("# ") || text.startsWith("git ") ||
                text.startsWith("docker ") || text.startsWith("npm ") || text.startsWith("cargo ") -> LogCategory.COMMAND

            else -> LogCategory.OUTPUT
        }

        return PrettyLogItem(
            index = index,
            rawEntry = entry,
            category = category,
            cleanedText = text,
            httpStatus = httpStatus,
            modelTag = modelTag,
            durationOrMetric = durationOrMetric,
            isProgressArtifact = false
        )
    }

    /**
     * Builds a beautifully colorized AnnotatedString for the log line,
     * highlighting tokens, keywords, file paths, and active search queries.
     */
    fun buildColorizedText(
        item: PrettyLogItem,
        searchQuery: String = ""
    ): AnnotatedString {
        val text = item.cleanedText
        if (text.isEmpty()) return AnnotatedString("")

        return buildAnnotatedString {
            append(text)

            // Base syntax highlighting
            when (item.category) {
                LogCategory.ERROR -> {
                    // Highlight error keywords in vivid coral red
                    highlightKeywords(
                        text,
                        listOf("error:", "failed", "failure", "exception", "fatal", "panic", "502", "500", "404"),
                        Color(0xFFFF6B6B),
                        FontWeight.Bold
                    )
                }
                LogCategory.WARN -> {
                    highlightKeywords(
                        text,
                        listOf("warn:", "warning:", "deprecated", "caution"),
                        Color(0xFFFBBF24),
                        FontWeight.Bold
                    )
                }
                LogCategory.AI_AGENT -> {
                    // Highlight tools & commands count in bright cyan
                    highlightRegex(text, "\\+\\s*\\d+\\s*\\w+", Color(0xFF38BDF8), FontWeight.SemiBold)
                    highlightKeywords(
                        text,
                        listOf("commands", "thoughts", "tools", "edit", "edits", "read"),
                        Color(0xFF38BDF8),
                        FontWeight.Medium
                    )
                    highlightKeywords(
                        text,
                        listOf("switched model to", "branch ai", "staged scope"),
                        Color(0xFFC084FC),
                        FontWeight.SemiBold
                    )
                }
                LogCategory.METRICS -> {
                    highlightRegex(
                        text,
                        "\\d+[mh]\\s*\\d*s?|\\d+\\.?\\d*\\s*s|\\d+\\s*TPS|TTFT|AVG",
                        Color(0xFF34D399),
                        FontWeight.SemiBold
                    )
                    highlightKeywords(
                        text,
                        listOf("Build ·", "Build auto", "OmniRoute"),
                        Color(0xFF2DD4BF),
                        FontWeight.Bold
                    )
                }
                LogCategory.COMMAND -> {
                    highlightRegex(text, "^\\s*[$#]\\s*\\w+", Color(0xFF22D3EE), FontWeight.Bold)
                }
                LogCategory.OUTPUT -> {
                    // Muted neutral
                }
                LogCategory.ALL -> {}
            }

            // Universal token highlights: paths, git commands, URLs, model names
            highlightRegex(
                text,
                "([~/][\\w./-]+|\\.[\\w./-]+)",
                Color(0xFFFDE047),
                FontWeight.Normal
            ) // file paths & extensions
            highlightRegex(
                text,
                "git\\s+(diff|add|commit|status|checkout|branch|push|pull|merge|rebase)",
                Color(0xFF67E8F9),
                FontWeight.SemiBold
            )
            highlightRegex(
                text,
                "(oneprovider/[\\w.-]+|gpt-[\\w.-]+|claude-[\\w.-]+|gemini-[\\w.-]+)",
                Color(0xFFE879F9),
                FontWeight.SemiBold
            )
            highlightRegex(text, "HTTP\\s+\\d{3}", Color(0xFFF87171), FontWeight.Bold)

            // Search query match highlights with high-visibility amber pill
            if (searchQuery.isNotBlank()) {
                val queryLower = searchQuery.lowercase(Locale.ROOT)
                val textLower = text.lowercase(Locale.ROOT)
                var startIndex = 0
                while (startIndex < textLower.length) {
                    val found = textLower.indexOf(queryLower, startIndex)
                    if (found == -1) break
                    val endIndex = found + queryLower.length
                    addStyle(
                        style = SpanStyle(
                            background = Color(0xFFEAB308),
                            color = Color(0xFF000000),
                            fontWeight = FontWeight.ExtraBold
                        ),
                        start = found,
                        end = endIndex
                    )
                    startIndex = endIndex
                }
            }
        }
    }

    private fun AnnotatedString.Builder.highlightKeywords(
        source: String,
        keywords: List<String>,
        color: Color,
        weight: FontWeight
    ) {
        val lower = source.lowercase(Locale.ROOT)
        for (kw in keywords) {
            val kwLower = kw.lowercase(Locale.ROOT)
            var start = 0
            while (start < lower.length) {
                val idx = lower.indexOf(kwLower, start)
                if (idx == -1) break
                addStyle(SpanStyle(color = color, fontWeight = weight), idx, idx + kwLower.length)
                start = idx + kwLower.length
            }
        }
    }

    private fun AnnotatedString.Builder.highlightRegex(
        source: String,
        regexStr: String,
        color: Color,
        weight: FontWeight
    ) {
        try {
            val pattern = Pattern.compile(regexStr, Pattern.CASE_INSENSITIVE)
            val matcher = pattern.matcher(source)
            while (matcher.find()) {
                addStyle(SpanStyle(color = color, fontWeight = weight), matcher.start(), matcher.end())
            }
        } catch (_: Exception) {
            // Ignore malformed regex
        }
    }
}

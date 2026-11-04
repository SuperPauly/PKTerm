package com.example.kitty

import java.nio.charset.StandardCharsets

/**
 * Extraction scopes supported by [TerminalTextExtractor].
 */
sealed interface ExtractionScope {
    object LastCommandOutput : ExtractionScope
    object CommandsOnly : ExtractionScope
    object VisibleScreen : ExtractionScope
    data class LastNLines(val n: Int) : ExtractionScope
    data class RowRange(val startAbsRow: Long, val endAbsRow: Long) : ExtractionScope
    object Everything : ExtractionScope
}

/**
 * Configuration options for text extraction.
 */
data class ExtractionOptions(
    val joinSoftWrappedRows: Boolean = true,
    val trimTrailingWhitespace: Boolean = true,
    val includeAlternateScreen: Boolean = false,
    val stripPrompts: Boolean = false,
    val maxBytes: Int = 1_048_576 // 1MB clamp
)

/**
 * Pure Kotlin emulator text extraction and DEC Mode 2034 JSON formatting.
 */
object TerminalTextExtractor {

    /**
     * Extracts text from [buffer] according to [scope] and [options].
     */
    fun extractText(
        buffer: TerminalBuffer,
        scope: ExtractionScope,
        options: ExtractionOptions = ExtractionOptions()
    ): String {
        if (buffer.isAlternateBuffer && !options.includeAlternateScreen && scope !is ExtractionScope.VisibleScreen) {
            return ""
        }

        val text = when (scope) {
            is ExtractionScope.LastCommandOutput -> extractLastCommandOutput(buffer, options)
            is ExtractionScope.CommandsOnly -> extractCommandsOnly(buffer, options)
            is ExtractionScope.VisibleScreen -> extractVisibleScreen(buffer, options)
            is ExtractionScope.LastNLines -> extractLastNLines(buffer, scope.n, options)
            is ExtractionScope.RowRange -> extractRowRange(buffer, scope.startAbsRow, scope.endAbsRow, options)
            is ExtractionScope.Everything -> extractEverything(buffer, options)
        }

        if (text.toByteArray(StandardCharsets.UTF_8).size > options.maxBytes) {
            val bytes = text.toByteArray(StandardCharsets.UTF_8)
            var count = options.maxBytes
            while (count > 0 && (bytes[count].toInt() and 0xC0) == 0x80) {
                count--
            }
            return String(bytes, 0, count, StandardCharsets.UTF_8)
        }
        return text
    }

    private fun extractLastCommandOutput(buffer: TerminalBuffer, options: ExtractionOptions): String {
        val blocks = buffer.oscState.commandBlocks
        val target = blocks.lastOrNull { it.outputStartRow != null && !it.superseded } ?: return ""
        val start = target.outputStartRow!!
        val end = target.outputEndRow ?: buffer.currentAbsoluteRowLong()
        return extractRowRange(buffer, start, end, options)
    }

    private fun extractCommandsOnly(buffer: TerminalBuffer, options: ExtractionOptions): String {
        val blocks = buffer.oscState.commandBlocks
        val commands = mutableListOf<String>()
        for (block in blocks) {
            if (block.superseded) continue
            val cmd = block.cmdline?.trim() ?: if (block.commandStartRow != null) {
                val end = block.outputStartRow ?: block.outputEndRow ?: (block.commandStartRow + 1)
                extractRowRange(buffer, block.commandStartRow, end, options).trim()
            } else {
                null
            }
            if (!cmd.isNullOrBlank()) {
                commands.add(cmd)
            }
        }
        return commands.joinToString("\n")
    }

    private fun extractVisibleScreen(buffer: TerminalBuffer, options: ExtractionOptions): String {
        val rows = buffer.rows
        val cols = buffer.cols
        val sb = StringBuilder()
        for (r in 0 until rows) {
            val row = buffer.getVisiblePrimitiveRow(r)
            val lineText = row.getRowText(cols, options.trimTrailingWhitespace)
            if (options.joinSoftWrappedRows && row.wrapped) {
                sb.append(lineText)
            } else {
                sb.append(lineText)
                if (r < rows - 1) sb.append('\n')
            }
        }
        val res = sb.toString()
        return if (options.trimTrailingWhitespace) res.trimEnd() else res
    }

    private fun extractRowRange(
        buffer: TerminalBuffer,
        startAbsRow: Long,
        endAbsRow: Long,
        options: ExtractionOptions
    ): String {
        val s = minOf(startAbsRow, endAbsRow)
        val e = maxOf(startAbsRow, endAbsRow)
        val cols = buffer.cols
        val sb = StringBuilder()

        val promptRanges = if (options.stripPrompts) {
            buffer.oscState.commandBlocks.mapNotNull { block ->
                val pStart = block.promptStartRow
                val pEnd = block.commandStartRow ?: block.outputStartRow
                if (pEnd != null && pEnd > pStart) pStart until pEnd else null
            }
        } else {
            emptyList()
        }

        for (abs in s..e) {
            if (options.stripPrompts && promptRanges.any { abs in it }) {
                continue
            }
            val row = buffer.getRowAtAbsolute(abs) ?: continue
            val lineText = row.getRowText(cols, options.trimTrailingWhitespace)
            if (options.joinSoftWrappedRows && row.wrapped) {
                sb.append(lineText)
            } else {
                sb.append(lineText)
                if (abs < e) sb.append('\n')
            }
        }
        val res = sb.toString()
        return if (options.trimTrailingWhitespace) res.trimEnd() else res
    }

    private fun extractLastNLines(buffer: TerminalBuffer, n: Int, options: ExtractionOptions): String {
        if (n <= 0) return ""
        val currentAbs = buffer.currentAbsoluteRowLong()
        val oldestAbs = buffer.totalScrolledRows - buffer.getScrollbackLinesCount()
        val startAbs = maxOf(oldestAbs, currentAbs - n + 1)
        return extractRowRange(buffer, startAbs, currentAbs, options)
    }

    private fun extractEverything(buffer: TerminalBuffer, options: ExtractionOptions): String {
        val oldestAbs = buffer.totalScrolledRows - buffer.getScrollbackLinesCount()
        val currentAbs = buffer.currentAbsoluteRowLong()
        return extractRowRange(buffer, oldestAbs, currentAbs, options)
    }
}

/**
 * Formatter for DEC Mode 2034 (Contour SBQUERY) responses.
 */
object DecMode2034Formatter {

    fun formatBlocksJson(blocks: List<CommandBlock>, buffer: TerminalBuffer): String {
        val sb = StringBuilder()
        sb.append("{\"version\":1,\"blocks\":[")
        for (i in blocks.indices) {
            if (i > 0) sb.append(',')
            val block = blocks[i]
            val cmdline = truncateUtf8Bytes(block.cmdline ?: extractCommandText(buffer, block), 4096)
            val promptText = extractPromptText(buffer, block)
            val outputText = extractOutputText(buffer, block)
            val lineCount = if (outputText.isEmpty()) 0 else outputText.count { it == '\n' } + 1
            val exitCode = block.exitCode ?: -1

            sb.append('{')
            sb.append("\"command\":\"").append(escapeJsonString(cmdline)).append("\",")
            sb.append("\"prompt\":\"").append(escapeJsonString(promptText)).append("\",")
            sb.append("\"output\":\"").append(escapeJsonString(outputText)).append("\",")
            sb.append("\"exitCode\":").append(exitCode).append(',')
            sb.append("\"finished\":").append(block.finished).append(',')
            sb.append("\"outputLineCount\":").append(lineCount)
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    fun extractCommandText(buffer: TerminalBuffer, block: CommandBlock): String {
        val start = block.commandStartRow ?: return ""
        val end = block.outputStartRow ?: block.outputEndRow ?: (start + 1)
        return TerminalTextExtractor.extractText(
            buffer,
            ExtractionScope.RowRange(start, end),
            ExtractionOptions(joinSoftWrappedRows = true, trimTrailingWhitespace = true)
        ).trim()
    }

    fun extractPromptText(buffer: TerminalBuffer, block: CommandBlock): String {
        val start = block.promptStartRow
        val end = block.commandStartRow ?: block.outputStartRow ?: start
        return TerminalTextExtractor.extractText(
            buffer,
            ExtractionScope.RowRange(start, end),
            ExtractionOptions(joinSoftWrappedRows = true, trimTrailingWhitespace = true)
        ).trim()
    }

    fun extractOutputText(buffer: TerminalBuffer, block: CommandBlock): String {
        val start = block.outputStartRow ?: return ""
        val end = block.outputEndRow ?: buffer.currentAbsoluteRowLong()
        return TerminalTextExtractor.extractText(
            buffer,
            ExtractionScope.RowRange(start, end),
            ExtractionOptions(joinSoftWrappedRows = true, trimTrailingWhitespace = true)
        )
    }

    fun escapeJsonString(input: String): String {
        val sb = StringBuilder(input.length + 16)
        for (i in 0 until input.length) {
            val ch = input[i]
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000c' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                in '\u0000'..'\u001f' -> {
                    sb.append(String.format("\\u%04x", ch.code))
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun truncateUtf8Bytes(input: String, maxBytes: Int = 4096): String {
        val utf8 = input.toByteArray(StandardCharsets.UTF_8)
        if (utf8.size <= maxBytes) return input
        var count = maxBytes
        while (count > 0 && (utf8[count].toInt() and 0xC0) == 0x80) {
            count--
        }
        val truncated = String(utf8, 0, count, StandardCharsets.UTF_8)
        return "$truncated\u2026"
    }
}

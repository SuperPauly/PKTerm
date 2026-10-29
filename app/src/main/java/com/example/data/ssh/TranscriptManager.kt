package com.example.data.ssh

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TranscriptEntry(
    val timestamp: Long = System.currentTimeMillis(),
    val text: String
) {
    fun formattedTimestamp(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }

    fun formattedShortTime(): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }
}

object TranscriptManager {

    /**
     * Single-pass linear ANSI escape sequence and carriage-return stripper.
     * Avoids Regex engine backtracking and intermediate String allocations during heavy output.
     */
    fun stripAnsi(raw: String): String {
        if (raw.isEmpty()) return ""
        if (!raw.contains('\u001B') && !raw.contains('\r')) return raw

        val sb = StringBuilder(raw.length)
        var i = 0
        val len = raw.length
        while (i < len) {
            val c = raw[i]
            if (c == '\r') {
                i++
                continue
            }
            if (c == '\u001B') {
                if (i + 1 >= len) break
                when (raw[i + 1]) {
                    '[' -> {
                        // CSI sequence: skip until final byte in 0x40..0x7E
                        i += 2
                        while (i < len && (raw[i].code < 0x40 || raw[i].code > 0x7E)) {
                            i++
                        }
                        i++ // skip final byte
                    }
                    ']', '_' -> {
                        // OSC or APC sequence: skip until BEL (\u0007) or ST (ESC \)
                        i += 2
                        while (i < len) {
                            if (raw[i] == '\u0007') {
                                i++
                                break
                            }
                            if (raw[i] == '\u001B' && i + 1 < len && raw[i + 1] == '\\') {
                                i += 2
                                break
                            }
                            i++
                        }
                    }
                    '(', ')', '*', '+' -> {
                        i += 3
                    }
                    else -> {
                        i += 2
                    }
                }
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    fun generateTranscript(
        entries: List<TranscriptEntry>,
        sessionTitle: String,
        includeHeader: Boolean = true
    ): String {
        val sb = StringBuilder()
        if (includeHeader) {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
            sb.appendLine("==================================================")
            sb.appendLine("        VT-Neo Terminal Transcript Log            ")
            sb.appendLine("==================================================")
            sb.appendLine("Session: $sessionTitle")
            sb.appendLine("Exported: ${sdf.format(Date())}")
            sb.appendLine("Total Entries: ${entries.size}")
            sb.appendLine("==================================================")
            sb.appendLine()
        }

        for (entry in entries) {
            sb.append("[${entry.formattedTimestamp()}] ")
            sb.appendLine(entry.text)
        }

        return sb.toString()
    }

    fun saveTranscriptToFile(
        context: Context,
        sessionTitle: String,
        transcriptContent: String
    ): File {
        val transcriptsDir = File(context.filesDir, "transcripts")
        if (!transcriptsDir.exists()) {
            transcriptsDir.mkdirs()
        }

        val safeTitle = sessionTitle.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(30)
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val file = File(transcriptsDir, "transcript_${safeTitle}_$timeStamp.txt")
        file.writeText(transcriptContent, Charsets.UTF_8)
        return file
    }

    fun listSavedTranscripts(context: Context): List<File> {
        val transcriptsDir = File(context.filesDir, "transcripts")
        if (!transcriptsDir.exists()) return emptyList()
        return transcriptsDir.listFiles()?.filter { it.isFile && it.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }
}

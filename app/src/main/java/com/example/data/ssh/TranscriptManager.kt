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

    private val ANSI_REGEX = Regex("\u001B\\[[;?0-9]*[a-zA-Z]|\u001B\\][^\u0007]*\u0007|\u001B[()][A-Z0-9]")

    fun stripAnsi(raw: String): String {
        return raw.replace(ANSI_REGEX, "")
            .replace("\r", "")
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
            sb.appendLine("       KittySSH Terminal Transcript Log           ")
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

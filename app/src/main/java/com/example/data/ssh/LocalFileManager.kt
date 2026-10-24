package com.example.data.ssh

import android.content.Context
import java.io.File

data class LocalFileItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedTimeSeconds: Long
) {
    val formattedSize: String
        get() {
            if (isDirectory) return "<DIR>"
            if (sizeBytes < 1024) return "$sizeBytes B"
            val kb = sizeBytes / 1024.0
            if (kb < 1024) return String.format("%.1f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024) return String.format("%.1f MB", mb)
            val gb = mb / 1024.0
            return String.format("%.2f GB", gb)
        }

    val fileExtension: String
        get() = if (isDirectory) "" else name.substringAfterLast('.', "")
}

object LocalFileManager {

    fun getRootDirectory(context: Context): File {
        val dir = File(context.filesDir, "local_storage")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun listDirectory(dir: File): List<LocalFileItem> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val items = mutableListOf<LocalFileItem>()
        val files = dir.listFiles() ?: emptyArray()
        for (f in files) {
            items.add(
                LocalFileItem(
                    name = f.name,
                    path = f.absolutePath,
                    isDirectory = f.isDirectory,
                    sizeBytes = if (f.isDirectory) 4096L else f.length(),
                    modifiedTimeSeconds = f.lastModified() / 1000L
                )
            )
        }
        return items.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    fun createDirectory(parent: File, name: String): File {
        val dir = File(parent, name)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun createFile(parent: File, name: String, content: String = ""): File {
        val file = File(parent, name)
        if (!file.exists()) {
            file.writeText(content, Charsets.UTF_8)
        }
        return file
    }

    fun delete(file: File): Boolean {
        return if (file.isDirectory) {
            file.deleteRecursively()
        } else {
            file.delete()
        }
    }
}

package com.example.data.ssh

data class SftpItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val permissions: String,
    val permissionsOctal: Int,
    val modifiedTimeSeconds: Long,
    val isLink: Boolean = false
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

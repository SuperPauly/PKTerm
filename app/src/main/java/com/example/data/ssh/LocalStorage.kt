package com.example.data.ssh

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import java.io.File

/** App-private local storage for the SFTP explorer, keeping java.io out of UI. Paths are absolute strings. */
class LocalStorage(root: File) {
    val rootPath: String = root.absolutePath

    fun list(path: String): List<LocalFileItem> = LocalFileManager.listDirectory(File(path))

    fun createDirectory(parentPath: String, name: String) {
        LocalFileManager.createDirectory(File(parentPath), name)
    }

    fun createFile(parentPath: String, name: String, content: String = "") {
        LocalFileManager.createFile(File(parentPath), name, content)
    }

    fun delete(path: String): Boolean = LocalFileManager.delete(File(path))

    /** Copies the content behind [uri] into [destDirPath]/[name]; no-op when the resolver has no stream. */
    fun importFrom(resolver: ContentResolver, uri: Uri, destDirPath: String, name: String) {
        resolver.openInputStream(uri)?.use { input ->
            File(destDirPath, name).outputStream().use { output -> input.copyTo(output) }
        }
    }

    companion object {
        fun forContext(context: Context): LocalStorage = LocalStorage(LocalFileManager.getRootDirectory(context))
    }
}

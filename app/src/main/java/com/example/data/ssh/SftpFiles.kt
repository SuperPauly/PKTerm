package com.example.data.ssh

import android.content.ContentResolver
import android.net.Uri
import com.jcraft.jsch.Session
import java.io.File

/** SFTP browsing and transfers for the explorer, keeping JSch and java.io streams out of UI. */
class SftpFiles(getSession: () -> Session?) {
    private val sftp = SftpClientManager(getSession)

    suspend fun listDirectory(path: String): List<SftpItem> = sftp.listDirectory(path)

    suspend fun createDirectory(path: String) = sftp.createDirectory(path)

    suspend fun delete(path: String, isDirectory: Boolean) = sftp.delete(path, isDirectory)

    suspend fun writeFileContent(path: String, content: String): Boolean = sftp.writeFileContent(path, content)

    suspend fun uploadLocal(localPath: String, remoteDir: String, name: String, progress: (Float) -> Unit) {
        val file = File(localPath)
        file.inputStream().use { stream ->
            sftp.uploadFile(stream, joinRemotePath(remoteDir, name), file.length(), progress)
        }
    }

    suspend fun downloadToLocal(remotePath: String, localDirPath: String, name: String, progress: (Float) -> Unit) {
        File(localDirPath, name).outputStream().use { os -> sftp.downloadFile(remotePath, os, progress) }
    }

    suspend fun downloadToUri(resolver: ContentResolver, uri: Uri, remotePath: String, progress: (Float) -> Unit) {
        resolver.openOutputStream(uri)?.use { os -> sftp.downloadFile(remotePath, os, progress) }
    }
}

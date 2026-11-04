package com.example.data.ssh

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Vector

class SftpClientManager(private val getSession: () -> Session?) {

    private var sftpChannel: ChannelSftp? = null

    private suspend fun ensureChannel(): ChannelSftp = withContext(Dispatchers.IO) {
        val ch = sftpChannel
        if (ch != null && ch.isConnected) {
            return@withContext ch
        }
        val session = getSession() ?: throw IllegalStateException("SSH Session is not connected")
        val newChannel = session.openChannel("sftp") as ChannelSftp
        newChannel.connect(10000)
        sftpChannel = newChannel
        newChannel
    }

    suspend fun getHomeDirectory(): String = withContext(Dispatchers.IO) {
        try {
            val channel = ensureChannel()
            channel.home
        } catch (e: Exception) {
            "/root"
        }
    }

    suspend fun listDirectory(path: String): List<SftpItem> = withContext(Dispatchers.IO) {
        val channel = ensureChannel()
        val vector: Vector<*> = channel.ls(path)
        val items = mutableListOf<SftpItem>()

        for (obj in vector) {
            if (obj is ChannelSftp.LsEntry) {
                val filename = obj.filename
                if (filename == "." || filename == "..") continue

                val attrs = obj.attrs
                val isDir = attrs.isDir
                val size = attrs.size
                val mtime = attrs.mTime.toLong()
                val permStr = attrs.permissionsString
                val permOctal = attrs.permissions

                val fullPath = if (path.endsWith("/")) "$path$filename" else "$path/$filename"

                items.add(
                    SftpItem(
                        name = filename,
                        path = fullPath,
                        isDirectory = isDir,
                        sizeBytes = size,
                        permissions = permStr,
                        permissionsOctal = permOctal,
                        modifiedTimeSeconds = mtime,
                        isLink = attrs.isLink
                    )
                )
            }
        }
        items.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    suspend fun readFileContent(remotePath: String): String = withContext(Dispatchers.IO) {
        val channel = ensureChannel()
        val baos = ByteArrayOutputStream()
        channel.get(remotePath, baos)
        baos.toString(Charsets.UTF_8.name())
    }

    suspend fun writeFileContent(remotePath: String, content: String): Boolean = withContext(Dispatchers.IO) {
        val channel = ensureChannel()
        val bais = ByteArrayInputStream(content.toByteArray(Charsets.UTF_8))
        channel.put(bais, remotePath, ChannelSftp.OVERWRITE)
        true
    }

    suspend fun downloadFile(
        remotePath: String,
        outputStream: OutputStream,
        progress: (Float) -> Unit
    ) = withContext(Dispatchers.IO) {
        val channel = ensureChannel()
        val attrs = channel.stat(remotePath)
        val totalSize = attrs.size.coerceAtLeast(1L)
        var transferred = 0L

        channel.get(
            remotePath,
            object : OutputStream() {
                override fun write(b: Int) {
                    outputStream.write(b)
                    transferred++
                    progress(transferred.toFloat() / totalSize)
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    outputStream.write(b, off, len)
                    transferred += len
                    progress(transferred.toFloat() / totalSize)
                }

                override fun flush() {
                    outputStream.flush()
                }
            }
        )
    }

    suspend fun uploadFile(
        localStream: InputStream,
        remotePath: String,
        totalBytes: Long,
        progress: (Float) -> Unit
    ) = withContext(Dispatchers.IO) {
        val channel = ensureChannel()
        var transferred = 0L
        val monitoredStream = object : InputStream() {
            override fun read(): Int {
                val b = localStream.read()
                if (b != -1) {
                    transferred++
                    if (totalBytes > 0) progress(transferred.toFloat() / totalBytes)
                }
                return b
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val count = localStream.read(b, off, len)
                if (count > 0) {
                    transferred += count
                    if (totalBytes > 0) progress(transferred.toFloat() / totalBytes)
                }
                return count
            }

            override fun close() {
                localStream.close()
            }
        }
        channel.put(monitoredStream, remotePath, ChannelSftp.OVERWRITE)
    }

    suspend fun createDirectory(path: String) = withContext(Dispatchers.IO) {
        val channel = ensureChannel()
        channel.mkdir(path)
    }

    suspend fun delete(path: String, isDirectory: Boolean) = withContext(Dispatchers.IO) {
        val channel = ensureChannel()
        if (isDirectory) {
            channel.rmdir(path)
        } else {
            channel.rm(path)
        }
    }

    suspend fun rename(oldPath: String, newPath: String) = withContext(Dispatchers.IO) {
        val channel = ensureChannel()
        channel.rename(oldPath, newPath)
    }

    suspend fun chmod(permissions: Int, path: String) = withContext(Dispatchers.IO) {
        val channel = ensureChannel()
        channel.chmod(permissions, path)
    }

    fun close() {
        try {
            sftpChannel?.disconnect()
            sftpChannel = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

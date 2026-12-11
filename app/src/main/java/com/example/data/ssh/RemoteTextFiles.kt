package com.example.data.ssh

import com.jcraft.jsch.Session

/** Remote text read/write over SFTP, keeping JSch and SFTP types out of editor screens. */
class RemoteTextFiles(getSession: () -> Session?) {
    private val sftp = SftpClientManager(getSession)

    suspend fun readFileContent(remotePath: String): String = sftp.readFileContent(remotePath)

    suspend fun writeFileContent(remotePath: String, content: String): Boolean =
        sftp.writeFileContent(remotePath, content)
}

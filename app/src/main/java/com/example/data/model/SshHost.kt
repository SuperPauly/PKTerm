package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

enum class SshAuthType {
    PASSWORD,
    PRIVATE_KEY,
    INTERACTIVE
}

const val DEFAULT_TERMINAL_TYPE = "xterm-256color"
const val KITTY_TERMINAL_TYPE = "xterm-kitty"

@Entity(tableName = "ssh_hosts")
data class SshHost(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val host: String,
    val port: Int = 22,
    val username: String = "root",
    val authType: SshAuthType = SshAuthType.PASSWORD,
    val encryptedSecret: String = "", // password or key passphrase encrypted via KeystoreManager
    val keyId: String? = null,
    val defaultThemeId: String = "aztec",
    val keepAliveIntervalSeconds: Int = 30,
    val startupCommand: String = "",
    val terminalType: String = DEFAULT_TERMINAL_TYPE,
    val isFavorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val lastConnectedAt: Long = 0L
)

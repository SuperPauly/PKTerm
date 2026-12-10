package com.example.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.core.contracts.TransportKind
import java.util.UUID

/**
 * Room entity representing a saved SSH connection profile / session.
 * Stores hostnames, usernames, ports, authentication credentials,
 * associated private keys, and profile customization.
 */
@Entity(tableName = "machine_profiles")
data class MachineProfileEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val name: String, // Profile display name / label (e.g. "Production VPS")
    val host: String, // Hostname or IP address
    val port: Int = 22, // SSH port, default 22
    val username: String = "root", // SSH login username
    val authType: SshAuthType = SshAuthType.PASSWORD,
    val encryptedPassword: String = "", // AES-256 encrypted password or private key passphrase
    val privateKeyId: String? = null, // References SshKeyEntity.id
    val privateKeyAlias: String? = null, // Human-readable alias of associated key
    @ColumnInfo(defaultValue = "'Default'")
    val groupTag: String = "Default", // Category / Group (e.g., "Production", "Staging", "Dev")
    @ColumnInfo(defaultValue = "'#3B82F6'")
    val colorHex: String = "#3B82F6", // Profile accent color hex
    val startupCommand: String = "", // Optional command run on connect (e.g., "tmux a || tmux")
    val defaultThemeId: String = "aztec", // Default terminal color theme
    val isFavorite: Boolean = false, // Pinned / favorite status
    val lastConnectedAt: Long = 0L, // Timestamp of last connection
    val createdAt: Long = System.currentTimeMillis(),
    val keepAliveIntervalSeconds: Int = 30,
    val terminalType: String = DEFAULT_TERMINAL_TYPE,
    @ColumnInfo(defaultValue = "'SSH'")
    val transportKind: TransportKind = TransportKind.SSH
) {
    /**
     * Converts this SavedSessionEntity to an SshHost model for SessionManager compatibility.
     */
    fun toSshHost(): SshHost = SshHost(
        id = id,
        label = name,
        host = host,
        port = port,
        username = username,
        authType = authType,
        encryptedSecret = encryptedPassword,
        keyId = privateKeyId,
        defaultThemeId = defaultThemeId,
        startupCommand = startupCommand,
        keepAliveIntervalSeconds = keepAliveIntervalSeconds,
        terminalType = terminalType,
        isFavorite = isFavorite,
        createdAt = createdAt,
        lastConnectedAt = lastConnectedAt
    )

    companion object {
        fun fromSshHost(host: SshHost, keyAlias: String? = null, groupTag: String = "Default"): SavedSessionEntity = SavedSessionEntity(
            id = host.id,
            name = host.label,
            host = host.host,
            port = host.port,
            username = host.username,
            authType = host.authType,
            encryptedPassword = host.encryptedSecret,
            privateKeyId = host.keyId,
            privateKeyAlias = keyAlias,
            groupTag = groupTag,
            defaultThemeId = host.defaultThemeId,
            startupCommand = host.startupCommand,
            keepAliveIntervalSeconds = host.keepAliveIntervalSeconds,
            terminalType = host.terminalType,
            isFavorite = host.isFavorite,
            lastConnectedAt = host.lastConnectedAt,
            createdAt = host.createdAt
        )
    }
}

typealias SavedSessionEntity = MachineProfileEntity

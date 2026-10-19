package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "ssh_keys")
data class SshKeyEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val keyType: String, // "RSA", "ECDSA", "ED25519"
    val publicKey: String,
    val encryptedPrivateKey: String, // Private key encrypted with Android KeyStore AES-256-GCM
    val fingerprint: String,
    val hasPassphrase: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "ssh_snippets")
data class SnippetEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val command: String,
    val description: String = "",
    val category: String = "General"
)

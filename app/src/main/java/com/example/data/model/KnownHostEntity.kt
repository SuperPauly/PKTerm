package com.example.data.model

import androidx.room.Entity

@Entity(
    tableName = "ssh_known_hosts",
    primaryKeys = ["host", "port"]
)
data class KnownHostEntity(
    val host: String,
    val port: Int = 22,
    val keyType: String,
    val fingerprintSha256: String,
    val fingerprintMd5: String = "",
    val publicKeyBase64: String = "",
    val serverLabel: String = "",
    val trustedAt: Long = System.currentTimeMillis(),
    val lastSeenAt: Long = System.currentTimeMillis()
)

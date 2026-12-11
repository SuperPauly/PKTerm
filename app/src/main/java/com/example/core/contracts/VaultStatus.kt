package com.example.core.contracts

/** Read-only description of the credential vault, safe for UI display. */
data class VaultStatus(
    val provider: String,
    val keyAlias: String,
    val transformation: String,
    val keySizeBits: Int,
    val gcmTagBits: Int,
    val hardwareKeystoreActive: Boolean
)

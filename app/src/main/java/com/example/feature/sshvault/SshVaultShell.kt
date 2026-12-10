package com.example.feature.sshvault

import com.example.core.contracts.Outcome
import com.example.core.contracts.VaultError

class SshVaultShell(
    private val decryptSecret: (String) -> Outcome<String, VaultError>,
    private val encryptSecret: (String) -> Outcome<String, VaultError>,
    private val probeServer: suspend (String, Int) -> Result<String>,
    val isEncryptedEnvelope: (String) -> Boolean,
) {
    fun decrypt(value: String): Outcome<String, VaultError> = decryptSecret(value)

    fun encrypt(value: String): Outcome<String, VaultError> = encryptSecret(value)

    suspend fun probe(host: String, port: Int): Result<String> = probeServer(host, port)
}

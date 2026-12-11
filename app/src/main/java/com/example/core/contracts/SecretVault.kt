package com.example.core.contracts

/** Encrypts and decrypts stored credentials so UI code never touches the Android Keystore. */
interface SecretVault {
    fun encrypt(plainText: String): Outcome<String, VaultError>

    fun decrypt(encryptedText: String): Outcome<String, VaultError>

    fun status(): VaultStatus

    fun isEncryptedEnvelope(text: String): Boolean

    fun envelopePreview(text: String): String
}

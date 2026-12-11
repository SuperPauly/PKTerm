package com.example.data.security

import com.example.core.contracts.Outcome
import com.example.core.contracts.SecretVault
import com.example.core.contracts.VaultError
import com.example.core.contracts.VaultStatus

/** [SecretVault] backed by [KeystoreManager]; instantiated by app wiring. */
class KeystoreSecretVault : SecretVault {
    override fun encrypt(plainText: String): Outcome<String, VaultError> = KeystoreManager.encrypt(plainText)

    override fun decrypt(encryptedText: String): Outcome<String, VaultError> = KeystoreManager.decrypt(encryptedText)

    override fun status(): VaultStatus = KeystoreManager.getVaultStatus()

    override fun isEncryptedEnvelope(text: String): Boolean = KeystoreManager.isKeystoreEncryptedEnvelope(text)

    override fun envelopePreview(text: String): String = KeystoreManager.formatEncryptedEnvelopePreview(text)
}

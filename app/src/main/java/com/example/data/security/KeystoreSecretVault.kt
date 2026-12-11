package com.example.data.security

import com.example.core.contracts.Outcome
import com.example.core.contracts.SecretVault
import com.example.core.contracts.VaultError

/** [SecretVault] backed by [KeystoreManager]; instantiated by app wiring. */
class KeystoreSecretVault : SecretVault {
    override fun encrypt(plainText: String): Outcome<String, VaultError> = KeystoreManager.encrypt(plainText)

    override fun decrypt(encryptedText: String): Outcome<String, VaultError> = KeystoreManager.decrypt(encryptedText)
}

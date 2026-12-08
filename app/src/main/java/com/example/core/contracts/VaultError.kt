package com.example.core.contracts

/** Failures contain no secret material or provider diagnostics. */
sealed class VaultError(val description: String) {
    data object KeystoreUnavailable : VaultError("Android Keystore is unavailable.")
    data object EncryptionFailed : VaultError("Could not encrypt the credential.")
    data object DecryptionFailed : VaultError("Could not decrypt the saved credential.")
    data object InvalidCiphertext : VaultError("The saved credential is not a valid encrypted record.")
}

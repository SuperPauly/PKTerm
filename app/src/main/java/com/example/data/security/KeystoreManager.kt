package com.example.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.example.core.contracts.Outcome
import com.example.core.contracts.VaultError
import com.example.core.contracts.flatMap
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.io.encoding.Base64

private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val MASTER_KEY_ALIAS = "VtNeoMasterKey_v1"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val KEY_SIZE_BITS = 256
private const val GCM_IV_BYTES = 12
private const val GCM_TAG_BITS = 128
private const val BITS_PER_BYTE = 8
private const val IV_PREVIEW_LENGTH = 8
private const val CIPHERTEXT_PREVIEW_LENGTH = 16

/** Stores nonempty credentials in the existing AES-GCM `IV:CIPHERTEXT` format. */
object KeystoreManager {
    private val vault = KeystoreVault(AndroidVaultKey::load)

    fun encrypt(plainText: String): Outcome<String, VaultError> = vault.encrypt(plainText)

    fun decrypt(encryptedText: String): Outcome<String, VaultError> = vault.decrypt(encryptedText)

    /** A display predicate, not a substitute for handling decryption failures when using a secret. */
    fun isKeystoreEncryptedEnvelope(encryptedText: String): Boolean = when (val result = decrypt(encryptedText)) {
        is Outcome.Ok -> result.value.isNotEmpty()
        is Outcome.Err -> false
    }

    fun formatEncryptedEnvelopePreview(encryptedText: String): String {
        if (parseEnvelope(encryptedText) == null) return "Unsealed"
        val iv = encryptedText.substringBefore(':').take(IV_PREVIEW_LENGTH)
        val ciphertext = encryptedText.substringAfter(':').take(CIPHERTEXT_PREVIEW_LENGTH)
        return "AES-256-GCM[$iv…:$ciphertext…]"
    }

    data class KeystoreVaultStatus(
        val provider: String,
        val keyAlias: String,
        val transformation: String,
        val keySizeBits: Int,
        val gcmTagBits: Int,
        val hardwareKeystoreActive: Boolean
    )

    fun getVaultStatus(): KeystoreVaultStatus = KeystoreVaultStatus(
        provider = ANDROID_KEYSTORE,
        keyAlias = MASTER_KEY_ALIAS,
        transformation = TRANSFORMATION,
        keySizeBits = KEY_SIZE_BITS,
        gcmTagBits = GCM_TAG_BITS,
        hardwareKeystoreActive = AndroidVaultKey.load(createIfMissing = false).isOk
    )
}

internal class KeystoreVault(private val loadKey: (createIfMissing: Boolean) -> Outcome<SecretKey, VaultError>) {
    // Room uses the empty string to represent absence, not a stored credential.
    fun encrypt(plainText: String): Outcome<String, VaultError> = if (plainText.isEmpty()) {
        Outcome.Ok("")
    } else {
        loadKey(true).flatMap { key ->
            cryptoOutcome(VaultError.EncryptionFailed) {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
                "${Base64.encode(cipher.iv)}:${Base64.encode(encrypted)}"
            }
        }
    }

    fun decrypt(encryptedText: String): Outcome<String, VaultError> = when {
        encryptedText.isEmpty() -> Outcome.Ok("")
        else -> parseEnvelope(encryptedText)?.let { envelope ->
            loadKey(false).flatMap { key ->
                cryptoOutcome(VaultError.DecryptionFailed) {
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, envelope.iv))
                    cipher.doFinal(envelope.ciphertext).toString(Charsets.UTF_8)
                }
            }
        } ?: Outcome.Err(VaultError.InvalidCiphertext)
    }
}

private object AndroidVaultKey {
    fun load(createIfMissing: Boolean): Outcome<SecretKey, VaultError> = try {
        val key = synchronized(this) { getSecretKey(createIfMissing) }
        if (key == null) Outcome.Err(VaultError.KeystoreUnavailable) else Outcome.Ok(key)
    } catch (_: GeneralSecurityException) {
        Outcome.Err(VaultError.KeystoreUnavailable)
    } catch (_: IOException) {
        Outcome.Err(VaultError.KeystoreUnavailable)
    } catch (_: ProviderException) {
        Outcome.Err(VaultError.KeystoreUnavailable)
    } catch (_: SecurityException) {
        Outcome.Err(VaultError.KeystoreUnavailable)
    }

    private fun getSecretKey(createIfMissing: Boolean): SecretKey? {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return if (createIfMissing && !store.containsAlias(MASTER_KEY_ALIAS)) {
            generateMasterKey()
        } else {
            (store.getEntry(MASTER_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        }
    }

    private fun generateMasterKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_SIZE_BITS)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}

private data class VaultEnvelope(val iv: ByteArray, val ciphertext: ByteArray)

private fun parseEnvelope(text: String): VaultEnvelope? {
    val parts = text.split(':', limit = 3)
    val iv = parts.getOrNull(0)?.takeIf { parts.size == 2 }?.let(::decodeBase64)
    val ciphertext = parts.getOrNull(1)?.let(::decodeBase64)
    return if (iv?.size == GCM_IV_BYTES && ciphertext != null && ciphertext.size >= GCM_TAG_BITS / BITS_PER_BYTE) {
        VaultEnvelope(iv, ciphertext)
    } else {
        null
    }
}

private fun decodeBase64(value: String): ByteArray? = try {
    Base64.decode(value.filterNot(Char::isWhitespace))
} catch (_: IllegalArgumentException) {
    null
}

private inline fun <T> cryptoOutcome(error: VaultError, action: () -> T): Outcome<T, VaultError> = try {
    Outcome.Ok(action())
} catch (_: GeneralSecurityException) {
    Outcome.Err(error)
} catch (_: ProviderException) {
    Outcome.Err(error)
}

/** Bridges to existing import/export and SSH APIs that already report exceptions. */
internal class VaultOperationException(val error: VaultError) : IllegalStateException(error.description)

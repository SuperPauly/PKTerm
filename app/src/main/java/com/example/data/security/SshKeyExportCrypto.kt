package com.example.data.security

import android.util.Base64
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Passphrase KDF (PBKDF2-HMAC-SHA256) and AES-256-GCM helpers for SSH key export/import bundles.
 * Supports v3 (600,000 iterations) for all new exports and legacy v1/v2 (65,536+ iterations) on import.
 */
internal object SshKeyExportCrypto {

    const val BUNDLE_VERSION_V1 = 1
    const val BUNDLE_VERSION_V2 = 2
    const val BUNDLE_VERSION_V3 = 3
    const val BUNDLE_VERSION = BUNDLE_VERSION_V3
    const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    const val LEGACY_PBKDF2_ITERATIONS = 65_536
    const val PBKDF2_ITERATIONS = 600_000

    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val MAX_PBKDF2_ITERATIONS = 5_000_000
    private const val KEY_LENGTH_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12

    fun resolveBundleVersion(container: JSONObject): Int {
        val version = container.optInt("version", BUNDLE_VERSION_V1)
        require(version in BUNDLE_VERSION_V1..BUNDLE_VERSION_V3) {
            "Unsupported key bundle version: $version"
        }
        return version
    }

    fun resolveAndValidateIterations(container: JSONObject, version: Int): Int {
        val kdf = container.optString("kdf", "").trim()
        require(kdf.isEmpty() || kdf == PBKDF2_ALGORITHM) {
            "Unsupported KDF algorithm: $kdf"
        }
        val minIterations = if (version >= BUNDLE_VERSION_V3) PBKDF2_ITERATIONS else LEGACY_PBKDF2_ITERATIONS
        val iterations = if (version >= BUNDLE_VERSION_V3) {
            require(container.has("iterations")) {
                "Encrypted v$version key bundle is missing PBKDF2 iterations"
            }
            container.getInt("iterations")
        } else if (container.has("iterations")) {
            container.getInt("iterations")
        } else {
            LEGACY_PBKDF2_ITERATIONS
        }
        require(iterations in minIterations..MAX_PBKDF2_ITERATIONS) {
            "Invalid PBKDF2 iteration count: $iterations (minimum $minIterations for v$version)"
        }
        return iterations
    }

    fun encrypt(plaintext: String, passphrase: String): JSONObject {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }

        val secretBytes = deriveKeyBytes(passphrase, salt, PBKDF2_ITERATIONS)
        val ciphertext = try {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(secretBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        } finally {
            secretBytes.fill(0)
        }

        return JSONObject().apply {
            put("version", BUNDLE_VERSION)
            put("kdf", PBKDF2_ALGORITHM)
            put("iterations", PBKDF2_ITERATIONS)
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
        }
    }

    fun decrypt(
        saltBase64: String,
        ivBase64: String,
        ciphertextBase64: String,
        iterations: Int,
        passphrase: String
    ): String {
        require(iterations in LEGACY_PBKDF2_ITERATIONS..MAX_PBKDF2_ITERATIONS) {
            "Invalid PBKDF2 iteration count: $iterations"
        }
        val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
        require(salt.isNotEmpty() && iv.size == IV_BYTES && ciphertext.size > GCM_TAG_BITS / Byte.SIZE_BITS) {
            "Corrupted encrypted key payload"
        }

        return try {
            val secretBytes = deriveKeyBytes(passphrase, salt, iterations)
            val plainBytes = try {
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secretBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.doFinal(ciphertext)
            } finally {
                secretBytes.fill(0)
            }
            String(plainBytes, Charsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            throw IllegalArgumentException("Invalid passphrase or corrupted encrypted key data", e)
        }
    }

    private fun deriveKeyBytes(passphrase: String, salt: ByteArray, iterations: Int): ByteArray {
        val keySpec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(keySpec).encoded
        } finally {
            keySpec.clearPassword()
        }
    }
}

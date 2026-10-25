package com.example.data.security

import android.util.Base64
import com.example.data.model.SshKeyEntity
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Handles exporting and importing SSH private/public keys in both:
 * 1. Standard Private Key PEM format (with optional passphrase encryption)
 * 2. Portable JSON Key Backup Bundle format (.kittykeys.json) supporting single or multiple keys
 *    with optional PBKDF2-HMAC-SHA256 + AES-256-GCM passphrase encryption.
 */
object SshKeyExportManager {

    private const val BUNDLE_FORMAT_ID = "kittyssh-key-bundle"
    private const val BUNDLE_VERSION = 1
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PBKDF2_ITERATIONS = 65536
    private const val KEY_LENGTH_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12

    private const val ENCRYPTED_PEM_HEADER = "-----BEGIN KITTYSSH ENCRYPTED PRIVATE KEY-----"
    private const val ENCRYPTED_PEM_FOOTER = "-----END KITTYSSH ENCRYPTED PRIVATE KEY-----"

    data class ExportedKeyItem(
        val name: String,
        val keyType: String,
        val publicKey: String,
        val privateKeyPem: String,
        val fingerprint: String,
        val hasPassphrase: Boolean
    )

    /**
     * Decrypts the stored hardware-backed private key PEM from an [SshKeyEntity].
     */
    fun decryptStoredPrivateKey(keyEntity: SshKeyEntity): String {
        return try {
            KeystoreManager.decrypt(keyEntity.encryptedPrivateKey).trim()
        } catch (e: Exception) {
            throw IllegalStateException("Failed to decrypt stored key '${keyEntity.name}': ${e.message}", e)
        }
    }

    /**
     * Exports a single [SshKeyEntity]'s private key in PEM format.
     * - If [exportPassphrase] is empty, returns the raw decrypted private key PEM directly.
     * - If [exportPassphrase] is provided, encrypts the PEM payload with PBKDF2-HMAC-SHA256 + AES-256-GCM
     *   inside an armored PEM block so it can be safely stored on disk or shared and re-imported.
     */
    fun exportSingleKeyPem(
        keyEntity: SshKeyEntity,
        exportPassphrase: String = ""
    ): String {
        val rawPem = decryptStoredPrivateKey(keyEntity)
        if (exportPassphrase.isEmpty()) {
            return rawPem
        }

        val metadataJson = JSONObject().apply {
            put("name", keyEntity.name)
            put("keyType", keyEntity.keyType)
            put("publicKey", keyEntity.publicKey)
            put("privateKeyPem", rawPem)
            put("fingerprint", keyEntity.fingerprint)
            put("hasPassphrase", keyEntity.hasPassphrase)
        }.toString()

        val encryptedJson = encryptStringWithPassphrase(metadataJson, exportPassphrase)
        val armoredBase64 = Base64.encodeToString(
            encryptedJson.toString().toByteArray(Charsets.UTF_8),
            Base64.DEFAULT
        ).trim()

        return "$ENCRYPTED_PEM_HEADER\n$armoredBase64\n$ENCRYPTED_PEM_FOOTER"
    }

    /**
     * Exports a single key or a full list of [SshKeyEntity] items into a portable JSON bundle (`.kittykeys.json`).
     * Supports optional AES-256-GCM passphrase encryption.
     */
    fun exportKeyBundleJson(
        keys: List<SshKeyEntity>,
        exportPassphrase: String = ""
    ): String {
        val keysArray = JSONArray()
        for (entity in keys) {
            val rawPem = decryptStoredPrivateKey(entity)
            val obj = JSONObject().apply {
                put("name", entity.name)
                put("keyType", entity.keyType)
                put("publicKey", entity.publicKey)
                put("privateKeyPem", rawPem)
                put("fingerprint", entity.fingerprint)
                put("hasPassphrase", entity.hasPassphrase)
            }
            keysArray.put(obj)
        }

        val root = JSONObject().apply {
            put("format", BUNDLE_FORMAT_ID)
            put("version", BUNDLE_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("keyCount", keys.size)
        }

        if (exportPassphrase.isEmpty()) {
            root.put("encrypted", false)
            root.put("keys", keysArray)
        } else {
            val encryptedPayload = encryptStringWithPassphrase(keysArray.toString(), exportPassphrase)
            root.put("encrypted", true)
            root.put("kdf", PBKDF2_ALGORITHM)
            root.put("iterations", PBKDF2_ITERATIONS)
            root.put("salt", encryptedPayload.getString("salt"))
            root.put("iv", encryptedPayload.getString("iv"))
            root.put("ciphertext", encryptedPayload.getString("ciphertext"))
        }

        return root.toString(2)
    }

    /**
     * Checks whether raw input text represents a KittySSH JSON bundle or encrypted PEM block.
     */
    fun isJsonKeyBundle(rawInput: String): Boolean {
        val trimmed = rawInput.trim()
        return trimmed.startsWith("{") && trimmed.contains(BUNDLE_FORMAT_ID)
    }

    fun isEncryptedPemBlock(rawInput: String): Boolean {
        return rawInput.trim().startsWith(ENCRYPTED_PEM_HEADER)
    }

    /**
     * Parses any supported import payload:
     * 1. KittySSH JSON Key Bundle (`.kittykeys.json`, encrypted or unencrypted)
     * 2. KittySSH Passphrase-Encrypted Single PEM (`-----BEGIN KITTYSSH ENCRYPTED PRIVATE KEY-----`)
     * 3. Standard OpenSSH / RSA / ECDSA / PKCS#8 Private Key PEM (`-----BEGIN ... PRIVATE KEY-----`)
     *
     * Returns a list of [ExportedKeyItem] ready to be encrypted into Android Keystore and inserted into Room.
     */
    fun parseImportPayload(
        rawPayload: String,
        fallbackName: String = "imported_vps_key",
        fallbackPublicKey: String = "",
        passphrase: String = ""
    ): List<ExportedKeyItem> {
        val trimmed = rawPayload.trim()
        require(trimmed.isNotEmpty()) { "Key input cannot be empty" }

        // Case 1: KittySSH JSON Key Bundle (.kittykeys.json)
        if (isJsonKeyBundle(trimmed)) {
            val root = JSONObject(trimmed)
            val isEncrypted = root.optBoolean("encrypted", false)
            val keysArray = if (isEncrypted) {
                require(passphrase.isNotEmpty()) {
                    "This key bundle is passphrase-protected. Please enter the bundle passphrase."
                }
                val decryptedJsonStr = decryptStringWithPassphrase(
                    saltBase64 = root.getString("salt"),
                    ivBase64 = root.getString("iv"),
                    ciphertextBase64 = root.getString("ciphertext"),
                    iterations = root.optInt("iterations", PBKDF2_ITERATIONS),
                    passphrase = passphrase
                )
                JSONArray(decryptedJsonStr)
            } else {
                root.getJSONArray("keys")
            }

            val result = mutableListOf<ExportedKeyItem>()
            for (i in 0 until keysArray.length()) {
                val item = keysArray.getJSONObject(i)
                val pem = item.getString("privateKeyPem").trim()
                val name = item.optString("name", "$fallbackName-${i + 1}").trim().ifEmpty { "imported_key_${i + 1}" }
                val inspected = SshKeyGenerator.inspectImportedPrivateKey(
                    privateKeyPem = pem,
                    passphrase = "",
                    comment = "$name@kittyssh"
                )
                val pubKey = item.optString("publicKey", "").trim().ifEmpty {
                    inspected?.publicKeyOpenSsh ?: fallbackPublicKey.ifEmpty { "ssh-ed25519 (imported)" }
                }
                val keyType = item.optString("keyType", "").trim().ifEmpty {
                    inspected?.type?.label ?: inferKeyTypeFromPem(pem)
                }
                val fingerprint = item.optString("fingerprint", "").trim().ifEmpty {
                    inspected?.fingerprintSha256 ?: "SHA256:imported"
                }
                val hasPass = item.optBoolean("hasPassphrase", false)
                result.add(
                    ExportedKeyItem(
                        name = name,
                        keyType = keyType,
                        publicKey = pubKey,
                        privateKeyPem = pem,
                        fingerprint = fingerprint,
                        hasPassphrase = hasPass
                    )
                )
            }
            return result
        }

        // Case 2: KittySSH Passphrase-Encrypted Single PEM block
        if (isEncryptedPemBlock(trimmed)) {
            require(passphrase.isNotEmpty()) {
                "This exported key is passphrase-protected. Please enter the export passphrase."
            }
            val base64Body = trimmed
                .removePrefix(ENCRYPTED_PEM_HEADER)
                .removeSuffix(ENCRYPTED_PEM_FOOTER)
                .trim()
            val envelopeJsonStr = String(Base64.decode(base64Body, Base64.DEFAULT), Charsets.UTF_8)
            val envelope = JSONObject(envelopeJsonStr)
            val decryptedMetaStr = decryptStringWithPassphrase(
                saltBase64 = envelope.getString("salt"),
                ivBase64 = envelope.getString("iv"),
                ciphertextBase64 = envelope.getString("ciphertext"),
                iterations = envelope.optInt("iterations", PBKDF2_ITERATIONS),
                passphrase = passphrase
            )
            val meta = JSONObject(decryptedMetaStr)
            val pem = meta.getString("privateKeyPem").trim()
            val resolvedName = fallbackName.trim().let {
                if (it.isEmpty() || it == "imported_vps_key") meta.optString("name", "imported_vps_key") else it
            }
            return listOf(
                ExportedKeyItem(
                    name = resolvedName,
                    keyType = meta.optString("keyType", inferKeyTypeFromPem(pem)),
                    publicKey = fallbackPublicKey.trim().ifEmpty { meta.optString("publicKey", "") },
                    privateKeyPem = pem,
                    fingerprint = meta.optString("fingerprint", "SHA256:imported"),
                    hasPassphrase = meta.optBoolean("hasPassphrase", false)
                )
            )
        }

        // Case 3: Standard Raw Private Key PEM
        val cleanName = fallbackName.trim().ifEmpty { "imported_vps_key" }
        val inspected = SshKeyGenerator.inspectImportedPrivateKey(
            privateKeyPem = trimmed,
            passphrase = passphrase,
            comment = "$cleanName@kittyssh"
        )
        val resolvedPub = fallbackPublicKey.trim().ifEmpty {
            inspected?.publicKeyOpenSsh ?: "ssh-rsa (imported)"
        }
        val resolvedType = inspected?.type?.label ?: inferKeyTypeFromPem(trimmed)
        val resolvedFp = inspected?.fingerprintSha256 ?: "SHA256:imported"

        return listOf(
            ExportedKeyItem(
                name = cleanName,
                keyType = resolvedType,
                publicKey = resolvedPub,
                privateKeyPem = trimmed,
                fingerprint = resolvedFp,
                hasPassphrase = passphrase.isNotEmpty()
            )
        )
    }

    private fun inferKeyTypeFromPem(pem: String): String {
        return when {
            pem.contains("ED25519", ignoreCase = true) -> "Ed25519 (256-bit)"
            pem.contains("EC", ignoreCase = true) -> "ECDSA"
            else -> "RSA"
        }
    }

    private fun encryptStringWithPassphrase(plaintext: String, passphrase: String): JSONObject {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }

        val keySpec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
        val secretBytes = factory.generateSecret(keySpec).encoded
        val secretKey = SecretKeySpec(secretBytes, "AES")

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        return JSONObject().apply {
            put("iterations", PBKDF2_ITERATIONS)
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
        }
    }

    private fun decryptStringWithPassphrase(
        saltBase64: String,
        ivBase64: String,
        ciphertextBase64: String,
        iterations: Int,
        passphrase: String
    ): String {
        return try {
            val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
            val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
            val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)

            val keySpec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_LENGTH_BITS)
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            val secretBytes = factory.generateSecret(keySpec).encoded
            val secretKey = SecretKeySpec(secretBytes, "AES")

            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plainBytes = cipher.doFinal(ciphertext)
            String(plainBytes, Charsets.UTF_8)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid passphrase or corrupted encrypted key data", e)
        }
    }
}

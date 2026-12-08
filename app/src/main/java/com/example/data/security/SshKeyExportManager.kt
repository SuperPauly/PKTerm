package com.example.data.security

import android.util.Base64
import com.example.core.contracts.Outcome
import com.example.core.contracts.VaultError
import com.example.core.contracts.getOrElse
import com.example.data.model.DEFAULT_TERMINAL_TYPE
import com.example.data.model.SshAuthType
import com.example.data.model.SshHost
import com.example.data.model.SshKeyEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private inline fun <T : Any> JSONArray.entries(transform: (JSONObject, Int) -> T?): List<T> =
    (0 until length()).mapNotNull { index -> transform(getJSONObject(index), index) }

/**
 * Handles exporting and importing SSH private/public keys and linked server profiles in both:
 * 1. Standard Private Key PEM format (with optional passphrase encryption)
 * 2. Portable JSON Key & Host Backup Bundle format (.vtneokeys.json) supporting multiple keys
 *    and server connection profiles with optional PBKDF2-HMAC-SHA256 + AES-256-GCM passphrase encryption.
 */
object SshKeyExportManager {

    internal const val BUNDLE_FORMAT_ID = "vtneo-key-bundle"
    internal const val BUNDLE_VERSION = SshKeyExportCrypto.BUNDLE_VERSION
    internal const val LEGACY_PBKDF2_ITERATIONS = SshKeyExportCrypto.LEGACY_PBKDF2_ITERATIONS
    internal const val PBKDF2_ITERATIONS = SshKeyExportCrypto.PBKDF2_ITERATIONS

    internal const val ENCRYPTED_PEM_HEADER = "-----BEGIN VT-NEO ENCRYPTED PRIVATE KEY-----"
    internal const val ENCRYPTED_PEM_FOOTER = "-----END VT-NEO ENCRYPTED PRIVATE KEY-----"

    data class ExportedKeyItem(
        val id: String = UUID.randomUUID().toString(),
        val name: String,
        val keyType: String,
        val publicKey: String,
        val privateKeyPem: String,
        val fingerprint: String,
        val hasPassphrase: Boolean
    )

    data class ImportedBundleResult(
        val keys: List<ExportedKeyItem>,
        val hosts: List<SshHost> = emptyList()
    )

    /**
     * Decrypts the stored hardware-backed private key PEM from an [SshKeyEntity].
     */
    fun decryptStoredPrivateKey(
        keyEntity: SshKeyEntity,
        decryptSecret: (String) -> Outcome<String, VaultError> = KeystoreManager::decrypt
    ): String =
        when (val result = decryptSecret(keyEntity.encryptedPrivateKey)) {
            is Outcome.Ok -> result.value.trim().ifEmpty { throw VaultOperationException(VaultError.InvalidCiphertext) }
            is Outcome.Err -> throw VaultOperationException(result.error)
        }

    /**
     * Exports a single [SshKeyEntity]'s private key in PEM format.
     * - If [exportPassphrase] is empty, returns the raw decrypted private key PEM directly.
     * - If [exportPassphrase] is provided, encrypts the PEM payload with PBKDF2-HMAC-SHA256 + AES-256-GCM
     *   inside an armored PEM block so it can be safely stored on disk or shared and re-imported.
     */
    fun exportSingleKeyPem(
        keyEntity: SshKeyEntity,
        exportPassphrase: String = "",
        decryptSecret: (String) -> Outcome<String, VaultError> = KeystoreManager::decrypt
    ): String {
        val rawPem = decryptStoredPrivateKey(keyEntity, decryptSecret)
        if (exportPassphrase.isEmpty()) {
            return rawPem
        }

        val metadataJson = JSONObject().apply {
            put("id", keyEntity.id)
            put("name", keyEntity.name)
            put("keyType", keyEntity.keyType)
            put("publicKey", keyEntity.publicKey)
            put("privateKeyPem", rawPem)
            put("fingerprint", keyEntity.fingerprint)
            put("hasPassphrase", keyEntity.hasPassphrase)
        }.toString()

        val encryptedJson = SshKeyExportCrypto.encrypt(metadataJson, exportPassphrase)
        val armoredBase64 = Base64.encodeToString(
            encryptedJson.toString().toByteArray(Charsets.UTF_8),
            Base64.DEFAULT
        ).trim()

        return "$ENCRYPTED_PEM_HEADER\n$armoredBase64\n$ENCRYPTED_PEM_FOOTER"
    }

    /**
     * Exports a single key or a full list of [SshKeyEntity] items (plus optional [SshHost] server profiles)
     * into a portable JSON bundle (`.vtneokeys.json`).
     * Supports optional AES-256-GCM passphrase encryption.
     */
    fun exportKeyBundleJson(
        keys: List<SshKeyEntity>,
        hosts: List<SshHost> = emptyList(),
        exportPassphrase: String = "",
        decryptSecret: (String) -> Outcome<String, VaultError> = KeystoreManager::decrypt
    ): String {
        val keysArray = exportKeys(keys, decryptSecret)
        val hostsArray = JSONArray()
        for (host in hosts) {
            val plainSecret = decryptSecret(host.encryptedSecret).getOrElse { throw VaultOperationException(it) }
            val hostObj = JSONObject().apply {
                put("id", host.id)
                put("label", host.label)
                put("host", host.host)
                put("port", host.port)
                put("username", host.username)
                put("authType", host.authType.name)
                put("secret", plainSecret)
                if (host.keyId != null) put("keyId", host.keyId)
                put("defaultThemeId", host.defaultThemeId)
                put("keepAliveIntervalSeconds", host.keepAliveIntervalSeconds)
                put("startupCommand", host.startupCommand)
                put("terminalType", host.terminalType)
                put("isFavorite", host.isFavorite)
            }
            hostsArray.put(hostObj)
        }

        val root = JSONObject().apply {
            put("format", BUNDLE_FORMAT_ID)
            put("version", BUNDLE_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("keyCount", keys.size)
            put("hostCount", hosts.size)
        }

        if (exportPassphrase.isEmpty()) {
            root.put("encrypted", false)
            root.put("keys", keysArray)
            if (hosts.isNotEmpty()) {
                root.put("hosts", hostsArray)
            }
        } else {
            val combinedPayload = JSONObject().apply {
                put("keys", keysArray)
                put("hosts", hostsArray)
            }.toString()
            val encryptedPayload = SshKeyExportCrypto.encrypt(combinedPayload, exportPassphrase)
            root.put("encrypted", true)
            root.put("kdf", SshKeyExportCrypto.PBKDF2_ALGORITHM)
            root.put("iterations", SshKeyExportCrypto.PBKDF2_ITERATIONS)
            root.put("salt", encryptedPayload.getString("salt"))
            root.put("iv", encryptedPayload.getString("iv"))
            root.put("ciphertext", encryptedPayload.getString("ciphertext"))
        }

        return root.toString(2)
    }

    /**
     * Off-main-thread variant of [exportSingleKeyPem] for CPU-bound PBKDF2 key derivation.
     */
    suspend fun exportSingleKeyPemAsync(
        keyEntity: SshKeyEntity,
        exportPassphrase: String = "",
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        decryptSecret: (String) -> Outcome<String, VaultError> = KeystoreManager::decrypt
    ): String = withContext(dispatcher) {
        exportSingleKeyPem(
            keyEntity = keyEntity,
            exportPassphrase = exportPassphrase,
            decryptSecret = decryptSecret
        )
    }

    /**
     * Off-main-thread variant of [exportKeyBundleJson] for CPU-bound PBKDF2 key derivation.
     */
    suspend fun exportKeyBundleJsonAsync(
        keys: List<SshKeyEntity>,
        hosts: List<SshHost> = emptyList(),
        exportPassphrase: String = "",
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        decryptSecret: (String) -> Outcome<String, VaultError> = KeystoreManager::decrypt
    ): String = withContext(dispatcher) {
        exportKeyBundleJson(
            keys = keys,
            hosts = hosts,
            exportPassphrase = exportPassphrase,
            decryptSecret = decryptSecret
        )
    }

    /**
     * Off-main-thread variant of [parseImportPayloadWithHosts] for CPU-bound PBKDF2 key derivation.
     */
    suspend fun parseImportPayloadWithHostsAsync(
        rawPayload: String,
        fallbackName: String = "imported_vps_key",
        fallbackPublicKey: String = "",
        passphrase: String = "",
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        encryptSecret: (String) -> Outcome<String, VaultError> = KeystoreManager::encrypt
    ): ImportedBundleResult = withContext(dispatcher) {
        parseImportPayloadWithHosts(
            rawPayload = rawPayload,
            fallbackName = fallbackName,
            fallbackPublicKey = fallbackPublicKey,
            passphrase = passphrase,
            encryptSecret = encryptSecret
        )
    }

    /**
     * Checks whether raw input text represents a VT-Neo JSON bundle or encrypted PEM block.
     */
    fun isJsonKeyBundle(rawInput: String): Boolean {
        val trimmed = rawInput.trim()
        return trimmed.startsWith("{") && trimmed.contains(BUNDLE_FORMAT_ID)
    }

    fun isEncryptedPemBlock(rawInput: String): Boolean = rawInput.trim().startsWith(ENCRYPTED_PEM_HEADER)

    /**
     * Parses any supported import payload including both keys and optional saved server host profiles.
     */
    fun parseImportPayloadWithHosts(
        rawPayload: String,
        fallbackName: String = "imported_vps_key",
        fallbackPublicKey: String = "",
        passphrase: String = "",
        encryptSecret: (String) -> Outcome<String, VaultError> = KeystoreManager::encrypt
    ): ImportedBundleResult {
        val trimmed = rawPayload.trim()
        require(trimmed.isNotEmpty()) { "Key input cannot be empty" }

        if (isJsonKeyBundle(trimmed)) {
            val root = JSONObject(trimmed)
            val version = SshKeyExportCrypto.resolveBundleVersion(root)
            val isEncrypted = root.optBoolean("encrypted", false)
            var keysArray: JSONArray
            var hostsArray = JSONArray()

            if (isEncrypted) {
                require(passphrase.isNotEmpty()) {
                    "This key bundle is passphrase-protected. Please enter the bundle passphrase."
                }
                val iterations = SshKeyExportCrypto.resolveAndValidateIterations(root, version)
                val decryptedStr = SshKeyExportCrypto.decrypt(
                    saltBase64 = root.getString("salt"),
                    ivBase64 = root.getString("iv"),
                    ciphertextBase64 = root.getString("ciphertext"),
                    iterations = iterations,
                    passphrase = passphrase
                ).trim()
                if (decryptedStr.startsWith("{")) {
                    val combined = JSONObject(decryptedStr)
                    keysArray = combined.optJSONArray("keys") ?: JSONArray()
                    hostsArray = combined.optJSONArray("hosts") ?: JSONArray()
                } else {
                    keysArray = JSONArray(decryptedStr)
                }
            } else {
                keysArray = root.optJSONArray("keys") ?: JSONArray()
                hostsArray = root.optJSONArray("hosts") ?: JSONArray()
            }

            return ImportedBundleResult(
                keys = importKeys(keysArray, fallbackName, fallbackPublicKey),
                hosts = importHosts(hostsArray, encryptSecret)
            )
        }

        val singleOrList = parseImportPayload(
            rawPayload = rawPayload,
            fallbackName = fallbackName,
            fallbackPublicKey = fallbackPublicKey,
            passphrase = passphrase
        )
        return ImportedBundleResult(keys = singleOrList, hosts = emptyList())
    }

    fun parseImportPayload(
        rawPayload: String,
        fallbackName: String = "imported_vps_key",
        fallbackPublicKey: String = "",
        passphrase: String = ""
    ): List<ExportedKeyItem> {
        val trimmed = rawPayload.trim()
        require(trimmed.isNotEmpty()) { "Key input cannot be empty" }
        return when {
            isJsonKeyBundle(trimmed) -> parseImportPayloadWithHosts(
                trimmed, fallbackName, fallbackPublicKey, passphrase
            ).keys
            isEncryptedPemBlock(trimmed) -> listOf(parseEncryptedPem(trimmed, fallbackName, fallbackPublicKey, passphrase))
            else -> listOf(parsePlainPem(trimmed, fallbackName, fallbackPublicKey, passphrase))
        }
    }
}

private fun exportKeys(
    keys: List<SshKeyEntity>,
    decryptSecret: (String) -> Outcome<String, VaultError>
): JSONArray = JSONArray().apply {
    keys.forEach { entity ->
        val rawPem = SshKeyExportManager.decryptStoredPrivateKey(entity, decryptSecret)
        put(JSONObject().apply {
            put("id", entity.id)
            put("name", entity.name)
            put("keyType", entity.keyType)
            put("publicKey", entity.publicKey)
            put("privateKeyPem", rawPem)
            put("fingerprint", entity.fingerprint)
            put("hasPassphrase", entity.hasPassphrase)
        })
    }
}

private fun importKeys(
    keysArray: JSONArray,
    fallbackName: String,
    fallbackPublicKey: String
): List<SshKeyExportManager.ExportedKeyItem> =
    keysArray.entries { item, i ->
        val pem = item.getString("privateKeyPem").trim()
        val name = item.optString("name", "$fallbackName-${i + 1}").trim()
            .ifEmpty { "imported_key_${i + 1}" }
        val inspected = SshKeyGenerator.inspectImportedPrivateKey(pem, "", "$name@vtneo")
        SshKeyExportManager.ExportedKeyItem(
            id = item.optString("id", "").trim().ifEmpty { UUID.randomUUID().toString() },
            name = name,
            keyType = item.optString("keyType", "").trim().ifEmpty {
                inspected?.type?.label ?: inferKeyTypeFromPem(pem)
            },
            publicKey = item.optString("publicKey", "").trim().ifEmpty {
                inspected?.publicKeyOpenSsh ?: fallbackPublicKey.ifEmpty { "ssh-ed25519 (imported)" }
            },
            privateKeyPem = pem,
            fingerprint = item.optString("fingerprint", "").trim().ifEmpty {
                inspected?.fingerprintSha256 ?: "SHA256:imported"
            },
            hasPassphrase = item.optBoolean("hasPassphrase", false)
        )
    }

private fun importHosts(
    hostsArray: JSONArray,
    encryptSecret: (String) -> Outcome<String, VaultError>
) = hostsArray.entries { h, _ ->
    val hostAddr = h.optString("host", "").trim()
    if (hostAddr.isEmpty()) return@entries null
    val authType = runCatching {
        SshAuthType.valueOf(h.optString("authType", SshAuthType.PRIVATE_KEY.name))
    }.getOrDefault(SshAuthType.PRIVATE_KEY)
    SshHost(
        id = h.optString("id", "").trim().ifEmpty { UUID.randomUUID().toString() },
        label = h.optString("label", hostAddr).ifBlank { hostAddr },
        host = hostAddr,
        port = h.optInt("port", DEFAULT_SSH_PORT),
        username = h.optString("username", "root").ifBlank { "root" },
        authType = authType,
        encryptedSecret = encryptSecret(h.optString("secret", "")).getOrElse {
            throw VaultOperationException(it)
        },
        keyId = h.optString("keyId", "").trim().takeIf { it.isNotEmpty() },
        defaultThemeId = h.optString("defaultThemeId", "aztec"),
        keepAliveIntervalSeconds = h.optInt("keepAliveIntervalSeconds", DEFAULT_KEEP_ALIVE_SECONDS),
        startupCommand = h.optString("startupCommand", ""),
        terminalType = h.optString("terminalType", DEFAULT_TERMINAL_TYPE),
        isFavorite = h.optBoolean("isFavorite", false)
    )
}

/**
 * Parses a single PEM or encrypted PEM import payload.
 */
private const val DEFAULT_SSH_PORT = 22
private const val DEFAULT_KEEP_ALIVE_SECONDS = 30

private fun parseEncryptedPem(
    payload: String,
    fallbackName: String,
    fallbackPublicKey: String,
    passphrase: String
): SshKeyExportManager.ExportedKeyItem {
    require(passphrase.isNotEmpty()) {
        "This exported key is passphrase-protected. Please enter the export passphrase."
    }
    val body = payload.removePrefix(SshKeyExportManager.ENCRYPTED_PEM_HEADER)
        .removeSuffix(SshKeyExportManager.ENCRYPTED_PEM_FOOTER).trim()
    val envelope = JSONObject(String(Base64.decode(body, Base64.DEFAULT), Charsets.UTF_8))
    val version = if (envelope.has("version")) {
        SshKeyExportCrypto.resolveBundleVersion(envelope)
    } else {
        SshKeyExportCrypto.BUNDLE_VERSION_V2
    }
    val meta = JSONObject(SshKeyExportCrypto.decrypt(
        saltBase64 = envelope.getString("salt"),
        ivBase64 = envelope.getString("iv"),
        ciphertextBase64 = envelope.getString("ciphertext"),
        iterations = SshKeyExportCrypto.resolveAndValidateIterations(envelope, version),
        passphrase = passphrase
    ))
    val pem = meta.getString("privateKeyPem").trim()
    val requestedName = fallbackName.trim()
    return SshKeyExportManager.ExportedKeyItem(
        id = meta.optString("id", "").trim().ifEmpty { UUID.randomUUID().toString() },
        name = if (requestedName.isEmpty() || requestedName == "imported_vps_key") {
            meta.optString("name", "imported_vps_key")
        } else {
            requestedName
        },
        keyType = meta.optString("keyType", inferKeyTypeFromPem(pem)),
        publicKey = fallbackPublicKey.trim().ifEmpty { meta.optString("publicKey", "") },
        privateKeyPem = pem,
        fingerprint = meta.optString("fingerprint", "SHA256:imported"),
        hasPassphrase = meta.optBoolean("hasPassphrase", false)
    )
}

private fun parsePlainPem(
    pem: String,
    fallbackName: String,
    fallbackPublicKey: String,
    passphrase: String
): SshKeyExportManager.ExportedKeyItem {
    val name = fallbackName.trim().ifEmpty { "imported_vps_key" }
    val inspected = SshKeyGenerator.inspectImportedPrivateKey(pem, passphrase, "$name@vtneo")
    return SshKeyExportManager.ExportedKeyItem(
        name = name,
        keyType = inspected?.type?.label ?: inferKeyTypeFromPem(pem),
        publicKey = fallbackPublicKey.trim().ifEmpty { inspected?.publicKeyOpenSsh ?: "ssh-rsa (imported)" },
        privateKeyPem = pem,
        fingerprint = inspected?.fingerprintSha256 ?: "SHA256:imported",
        hasPassphrase = passphrase.isNotEmpty()
    )
}

private fun inferKeyTypeFromPem(pem: String): String = when {
    pem.contains("ED25519", ignoreCase = true) -> "Ed25519 (256-bit)"
    pem.contains("EC", ignoreCase = true) -> "ECDSA"
    else -> "RSA"
}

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

    private fun exportKeys(
        keys: List<SshKeyEntity>,
        decryptSecret: (String) -> Outcome<String, VaultError>
    ): JSONArray {
        val keysArray = JSONArray()
        for (entity in keys) {
            val rawPem = decryptStoredPrivateKey(entity, decryptSecret)
            val obj = JSONObject().apply {
                put("id", entity.id)
                put("name", entity.name)
                put("keyType", entity.keyType)
                put("publicKey", entity.publicKey)
                put("privateKeyPem", rawPem)
                put("fingerprint", entity.fingerprint)
                put("hasPassphrase", entity.hasPassphrase)
            }
            keysArray.put(obj)
        }
        return keysArray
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

            val keysResult = importKeys(keysArray, fallbackName, fallbackPublicKey)
            val hostsResult = importHosts(hostsArray, encryptSecret)
            return ImportedBundleResult(keys = keysResult, hosts = hostsResult)
        }

        val singleOrList = parseImportPayload(
            rawPayload = rawPayload,
            fallbackName = fallbackName,
            fallbackPublicKey = fallbackPublicKey,
            passphrase = passphrase
        )
        return ImportedBundleResult(keys = singleOrList, hosts = emptyList())
    }

    private fun importKeys(
        keysArray: JSONArray,
        fallbackName: String,
        fallbackPublicKey: String
    ): List<ExportedKeyItem> {
        val keysResult = mutableListOf<ExportedKeyItem>()
        for (i in 0 until keysArray.length()) {
            val item = keysArray.getJSONObject(i)
            val id = item.optString("id", "").trim().ifEmpty { UUID.randomUUID().toString() }
            val pem = item.getString("privateKeyPem").trim()
            val name = item.optString("name", "$fallbackName-${i + 1}").trim().ifEmpty { "imported_key_${i + 1}" }
            val inspected = SshKeyGenerator.inspectImportedPrivateKey(
                privateKeyPem = pem,
                passphrase = "",
                comment = "$name@vtneo"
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
            keysResult.add(
                ExportedKeyItem(
                    id = id,
                    name = name,
                    keyType = keyType,
                    publicKey = pubKey,
                    privateKeyPem = pem,
                    fingerprint = fingerprint,
                    hasPassphrase = hasPass
                )
            )
        }
        return keysResult
    }

    private fun importHosts(
        hostsArray: JSONArray,
        encryptSecret: (String) -> Outcome<String, VaultError>
    ): List<SshHost> {
        val hostsResult = mutableListOf<SshHost>()
        for (i in 0 until hostsArray.length()) {
            val h = hostsArray.getJSONObject(i)
            val hostAddr = h.optString("host", "").trim()
            if (hostAddr.isEmpty()) continue
            val authTypeName = h.optString("authType", SshAuthType.PRIVATE_KEY.name)
            val authType = runCatching { SshAuthType.valueOf(authTypeName) }.getOrDefault(SshAuthType.PRIVATE_KEY)
            val plainSecret = h.optString("secret", "")
            val encryptedSecret = encryptSecret(plainSecret).getOrElse { throw VaultOperationException(it) }
            hostsResult.add(
                SshHost(
                    id = h.optString("id", "").trim().ifEmpty { UUID.randomUUID().toString() },
                    label = h.optString("label", hostAddr).ifBlank { hostAddr },
                    host = hostAddr,
                    port = h.optInt("port", 22),
                    username = h.optString("username", "root").ifBlank { "root" },
                    authType = authType,
                    encryptedSecret = encryptedSecret,
                    keyId = h.optString("keyId", "").trim().takeIf { it.isNotEmpty() },
                    defaultThemeId = h.optString("defaultThemeId", "aztec"),
                    keepAliveIntervalSeconds = h.optInt("keepAliveIntervalSeconds", 30),
                    startupCommand = h.optString("startupCommand", ""),
                    terminalType = h.optString("terminalType", DEFAULT_TERMINAL_TYPE),
                    isFavorite = h.optBoolean("isFavorite", false)
                )
            )
        }
        return hostsResult
    }

    /**
     * Parses any supported import payload:
     * 1. VT-Neo JSON Key Bundle (`.vtneokeys.json`, encrypted or unencrypted)
     * 2. VT-Neo Passphrase-Encrypted Single PEM (`-----BEGIN VT-NEO ENCRYPTED PRIVATE KEY-----`)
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

        // Case 1: VT-Neo JSON Key Bundle (.vtneokeys.json)
        if (isJsonKeyBundle(trimmed)) {
            return parseImportPayloadWithHosts(
                rawPayload = trimmed,
                fallbackName = fallbackName,
                fallbackPublicKey = fallbackPublicKey,
                passphrase = passphrase
            ).keys
        }

        // Case 2: VT-Neo Passphrase-Encrypted Single PEM block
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
            val envelopeVersion = if (envelope.has("version")) {
                SshKeyExportCrypto.resolveBundleVersion(envelope)
            } else {
                SshKeyExportCrypto.BUNDLE_VERSION_V2
            }
            val iterations = SshKeyExportCrypto.resolveAndValidateIterations(envelope, envelopeVersion)
            val decryptedMetaStr = SshKeyExportCrypto.decrypt(
                saltBase64 = envelope.getString("salt"),
                ivBase64 = envelope.getString("iv"),
                ciphertextBase64 = envelope.getString("ciphertext"),
                iterations = iterations,
                passphrase = passphrase
            )
            val meta = JSONObject(decryptedMetaStr)
            val id = meta.optString("id", "").trim().ifEmpty { UUID.randomUUID().toString() }
            val pem = meta.getString("privateKeyPem").trim()
            val resolvedName = fallbackName.trim().let {
                if (it.isEmpty() || it == "imported_vps_key") meta.optString("name", "imported_vps_key") else it
            }
            return listOf(
                ExportedKeyItem(
                    id = id,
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
            comment = "$cleanName@vtneo"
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
}

private fun inferKeyTypeFromPem(pem: String): String = when {
    pem.contains("ED25519", ignoreCase = true) -> "Ed25519 (256-bit)"
    pem.contains("EC", ignoreCase = true) -> "ECDSA"
    else -> "RSA"
}

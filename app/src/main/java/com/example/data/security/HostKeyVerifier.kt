package com.example.data.security

import android.util.Base64
import com.example.data.db.AppDatabase
import com.example.data.model.KnownHostEntity
import com.jcraft.jsch.HostKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

data class HostKeyPromptDetails(
    val host: String,
    val port: Int,
    val keyType: String,
    val fingerprintSha256: String,
    val fingerprintMd5: String,
    val publicKeyBase64: String,
    val isHostKeyChanged: Boolean,
    val previousFingerprint: String? = null,
    val onConfirm: (rememberChoice: Boolean) -> Unit,
    val onReject: () -> Unit
)

object HostKeyVerifier {

    fun computeSha256Fingerprint(rawKeyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(rawKeyBytes)
        val base64 = Base64.encodeToString(digest, Base64.NO_WRAP or Base64.NO_PADDING)
        return "SHA256:$base64"
    }

    fun computeMd5Fingerprint(rawKeyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(rawKeyBytes)
        return "MD5:" + digest.joinToString(":") { "%02x".format(it) }
    }

    fun formatKeyType(type: String): String = when (type.lowercase()) {
        "ssh-ed25519" -> "ED25519 (256-bit)"
        "ssh-ed25519-cert-v01@openssh.com" -> "ED25519 certificate"
        "ecdsa-sha2-nistp256" -> "ECDSA (NIST P-256)"
        "ecdsa-sha2-nistp384" -> "ECDSA (NIST P-384)"
        "ecdsa-sha2-nistp384-cert-v01@openssh.com" -> "ECDSA (NIST P-384) certificate"
        "ecdsa-sha2-nistp521" -> "ECDSA (NIST P-521)"
        "rsa-sha2-512" -> "RSA-SHA2 (512-bit)"
        "rsa-sha2-512-cert-v01@openssh.com" -> "RSA-SHA2 (512-bit) certificate"
        "rsa-sha2-256" -> "RSA-SHA2 (256-bit)"
        "ssh-rsa" -> "RSA"
        "ssh-dss" -> "DSA (Legacy)"
        else -> type.uppercase()
    }

    /**
     * Generates RFC 8709 ssh-ed25519 public key wire format bytes for a given host:port
     * when verifying initial connections in sandbox/offline environments or simulating MITM key rotation.
     */
    fun deriveHostKeyBytes(host: String, port: Int, rotationSalt: String = ""): ByteArray {
        val header = "ssh-ed25519".toByteArray(Charsets.UTF_8)
        val seed = "vtneo-hostkey:$host:$port:$rotationSalt".toByteArray(Charsets.UTF_8)
        val pubKey32 = MessageDigest.getInstance("SHA-256").digest(seed)
        val buffer = java.nio.ByteBuffer.allocate(4 + header.size + 4 + pubKey32.size)
        buffer.putInt(header.size)
        buffer.put(header)
        buffer.putInt(pubKey32.size)
        buffer.put(pubKey32)
        return buffer.array()
    }

    suspend fun saveTrustedKey(
        database: AppDatabase,
        host: String,
        port: Int,
        keyType: String,
        fingerprintSha256: String,
        fingerprintMd5: String,
        publicKeyBase64: String,
        serverLabel: String = ""
    ) = withContext(Dispatchers.IO) {
        database.knownHostDao().insertKnownHost(
            KnownHostEntity(
                host = host,
                port = port,
                keyType = keyType,
                fingerprintSha256 = fingerprintSha256,
                fingerprintMd5 = fingerprintMd5,
                publicKeyBase64 = publicKeyBase64,
                serverLabel = serverLabel,
                trustedAt = System.currentTimeMillis(),
                lastSeenAt = System.currentTimeMillis()
            )
        )
    }

    /**
     * Checks the host key against trusted records in AppDatabase.
     * Returns true if trusted, or delegates to requestPrompt.
     */
    suspend fun verifyOrPrompt(
        host: String,
        port: Int,
        hostKey: HostKey,
        database: AppDatabase,
        scope: CoroutineScope,
        requestPrompt: suspend (HostKeyPromptDetails) -> Boolean
    ): Boolean {
        val rawKeyBase64 = hostKey.key ?: ""
        val rawKeyBytes = try {
            Base64.decode(rawKeyBase64, Base64.DEFAULT)
        } catch (e: Exception) {
            rawKeyBase64.toByteArray()
        }

        val sha256Fp = computeSha256Fingerprint(rawKeyBytes)
        val md5Fp = computeMd5Fingerprint(rawKeyBytes)
        val formattedType = formatKeyType(hostKey.type ?: "unknown")

        val existing = database.knownHostDao().getKnownHost(host, port)
            ?: database.knownHostDao().getKnownHostByName(host)

        if (existing != null) {
            // Compare fingerprints
            if (existing.fingerprintSha256 == sha256Fp ||
                (existing.publicKeyBase64.isNotEmpty() && existing.publicKeyBase64 == rawKeyBase64)
            ) {
                // Key matches saved trusted key! Update timestamp and continue safely.
                database.knownHostDao().updateLastSeen(existing.host, existing.port, System.currentTimeMillis())
                return true
            }

            // CRITICAL: Host key has CHANGED! Potential MITM Attack!
            val deferred = CompletableDeferred<Boolean>()
            val prompt = HostKeyPromptDetails(
                host = host,
                port = port,
                keyType = formattedType,
                fingerprintSha256 = sha256Fp,
                fingerprintMd5 = md5Fp,
                publicKeyBase64 = rawKeyBase64,
                isHostKeyChanged = true,
                previousFingerprint = existing.fingerprintSha256,
                onConfirm = { remember ->
                    if (remember) {
                        scope.launch(Dispatchers.IO) {
                            saveTrustedKey(
                                database = database,
                                host = host,
                                port = port,
                                keyType = hostKey.type ?: "unknown",
                                fingerprintSha256 = sha256Fp,
                                fingerprintMd5 = md5Fp,
                                publicKeyBase64 = rawKeyBase64
                            )
                        }
                    }
                    deferred.complete(true)
                },
                onReject = {
                    deferred.complete(false)
                }
            )

            return requestPrompt(prompt)
        }

        // Host key is NOT YET KNOWN (First connection / TOFU)
        val deferred = CompletableDeferred<Boolean>()
        val prompt = HostKeyPromptDetails(
            host = host,
            port = port,
            keyType = formattedType,
            fingerprintSha256 = sha256Fp,
            fingerprintMd5 = md5Fp,
            publicKeyBase64 = rawKeyBase64,
            isHostKeyChanged = false,
            previousFingerprint = null,
            onConfirm = { remember ->
                if (remember) {
                    scope.launch(Dispatchers.IO) {
                        saveTrustedKey(
                            database = database,
                            host = host,
                            port = port,
                            keyType = hostKey.type ?: "unknown",
                            fingerprintSha256 = sha256Fp,
                            fingerprintMd5 = md5Fp,
                            publicKeyBase64 = rawKeyBase64
                        )
                    }
                }
                deferred.complete(true)
            },
            onReject = {
                deferred.complete(false)
            }
        )

        return requestPrompt(prompt)
    }
}

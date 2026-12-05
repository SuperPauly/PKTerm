package com.example.data.security

import android.util.Base64
import com.example.data.db.AppDatabase
import com.example.data.db.KnownHostDao
import com.example.data.model.KnownHostEntity
import com.jcraft.jsch.HostKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

data class PresentedHostKey(
    val host: String,
    val port: Int,
    val keyType: String,
    val publicKeyBase64: String,
    val serverLabel: String = "",
    val keyChangedHint: Boolean = false
)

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

    private data class ComputedFingerprints(
        val sha256: String,
        val md5: String,
        val isHostKeyChanged: Boolean,
        val previousFingerprint: String?
    )

    private fun decodePublicKeyBytes(rawKeyBase64: String): ByteArray = try {
        Base64.decode(rawKeyBase64, Base64.DEFAULT)
    } catch (_: IllegalArgumentException) {
        rawKeyBase64.toByteArray(Charsets.UTF_8)
    }

    /**
     * Checks the host key against trusted records in [database].
     * Returns true if trusted or explicitly confirmed by the user, persisting
     * any newly trusted key before returning true.
     */
    suspend fun verifyOrPrompt(
        host: String,
        port: Int,
        hostKey: HostKey,
        database: AppDatabase,
        requestPrompt: suspend (HostKeyPromptDetails) -> Boolean
    ): Boolean = verifyHostKey(
        presented = PresentedHostKey(
            host = host,
            port = port,
            keyType = hostKey.type ?: "unknown",
            publicKeyBase64 = hostKey.key ?: ""
        ),
        knownHostDao = database.knownHostDao(),
        requestPrompt = requestPrompt
    )

    /**
     * Verifies [presented] against [knownHostDao], prompting via [requestPrompt] when unknown,
     * changed, or when [alwaysPrompt] is true. When accepted with remember enabled, persists the
     * trusted key before returning true.
     */
    suspend fun verifyHostKey(
        presented: PresentedHostKey,
        knownHostDao: KnownHostDao?,
        alwaysPrompt: Boolean = false,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        requestPrompt: suspend (HostKeyPromptDetails) -> Boolean
    ): Boolean {
        val rawKeyBytes = decodePublicKeyBytes(presented.publicKeyBase64)
        val sha256Fp = computeSha256Fingerprint(rawKeyBytes)
        val md5Fp = computeMd5Fingerprint(rawKeyBytes)
        val existing = knownHostDao?.let { dao ->
            withContext(ioDispatcher) {
                dao.getKnownHost(presented.host, presented.port)
                    ?: dao.getKnownHostByName(presented.host)
            }
        }
        val keyMatchesExisting = existing != null &&
            (existing.fingerprintSha256 == sha256Fp ||
                (existing.publicKeyBase64.isNotEmpty() && existing.publicKeyBase64 == presented.publicKeyBase64))

        return if (!alwaysPrompt && !presented.keyChangedHint && keyMatchesExisting && existing != null) {
            withContext(ioDispatcher) {
                knownHostDao?.updateLastSeen(existing.host, existing.port, System.currentTimeMillis())
            }
            true
        } else {
            val isChanged = presented.keyChangedHint || (existing != null && !keyMatchesExisting)
            promptAndPersist(
                presented = presented,
                fingerprints = ComputedFingerprints(
                    sha256 = sha256Fp,
                    md5 = md5Fp,
                    isHostKeyChanged = isChanged,
                    previousFingerprint = existing?.fingerprintSha256
                ),
                knownHostDao = knownHostDao,
                ioDispatcher = ioDispatcher,
                requestPrompt = requestPrompt
            )
        }
    }

    private suspend fun promptAndPersist(
        presented: PresentedHostKey,
        fingerprints: ComputedFingerprints,
        knownHostDao: KnownHostDao?,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        requestPrompt: suspend (HostKeyPromptDetails) -> Boolean
    ): Boolean {
        val rememberChoice = AtomicBoolean(true)
        val prompt = HostKeyPromptDetails(
            host = presented.host,
            port = presented.port,
            keyType = formatKeyType(presented.keyType),
            fingerprintSha256 = fingerprints.sha256,
            fingerprintMd5 = fingerprints.md5,
            publicKeyBase64 = presented.publicKeyBase64,
            isHostKeyChanged = fingerprints.isHostKeyChanged,
            previousFingerprint = fingerprints.previousFingerprint,
            onConfirm = { remember -> rememberChoice.set(remember) },
            onReject = { rememberChoice.set(false) }
        )

        val accepted = requestPrompt(prompt)
        if (accepted && rememberChoice.get() && knownHostDao != null) {
            withContext(ioDispatcher) {
                val now = System.currentTimeMillis()
                knownHostDao.insertKnownHost(
                    KnownHostEntity(
                        host = presented.host,
                        port = presented.port,
                        keyType = presented.keyType,
                        fingerprintSha256 = fingerprints.sha256,
                        fingerprintMd5 = fingerprints.md5,
                        publicKeyBase64 = presented.publicKeyBase64,
                        serverLabel = presented.serverLabel,
                        trustedAt = now,
                        lastSeenAt = now
                    )
                )
            }
        }
        return accepted
    }
}

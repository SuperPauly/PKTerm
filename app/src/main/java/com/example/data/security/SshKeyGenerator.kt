package com.example.data.security

import android.util.Base64
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair as JschKeyPair
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.ECGenParameterSpec

/**
 * Generates cryptographic SSH key pairs on device using JSch KeyPair (with Java Security fallback)
 * and formats OpenSSH public keys and authorized_keys / authorized_hosts installation commands.
 */
object SshKeyGenerator {

    enum class KeyType(
        val label: String,
        val shortName: String,
        val algorithm: String,
        val jschType: Int,
        val size: Int
    ) {
        ED25519("Ed25519 (256-bit)", "ED25519", "Ed25519", JschKeyPair.ED25519, 256),
        RSA_4096("RSA 4096-bit", "RSA-4096", "RSA", JschKeyPair.RSA, 4096),
        RSA_2048("RSA 2048-bit", "RSA-2048", "RSA", JschKeyPair.RSA, 2048),
        ECDSA_256("ECDSA P-256", "ECDSA-256", "EC", JschKeyPair.ECDSA, 256),
        ECDSA_384("ECDSA P-384", "ECDSA-384", "EC", JschKeyPair.ECDSA, 384),
        ECDSA_521("ECDSA P-521", "ECDSA-521", "EC", JschKeyPair.ECDSA, 521)
    }

    data class GeneratedSshKey(
        val type: KeyType,
        val publicKeyOpenSsh: String,
        val privateKeyPem: String,
        val fingerprintSha256: String,
        val fingerprintMd5: String = ""
    )

    /**
     * Generates an SSH keypair using JSch's native KeyPair generator so that both
     * the PEM private key and OpenSSH public key line are 100% compatible with JSch
     * session authentication and OpenSSH `.ssh/authorized_keys` / `.ssh/authorized_hosts`.
     */
    fun generateKeyPair(
        type: KeyType,
        comment: String = "kittyssh@android",
        passphrase: String = ""
    ): GeneratedSshKey {
        val cleanComment = comment.trim().ifEmpty { "kittyssh@android" }
        try {
            val jsch = JSch()
            val jschKeyPair = JschKeyPair.genKeyPair(jsch, type.jschType, type.size)
            val privOut = ByteArrayOutputStream()
            val pubOut = ByteArrayOutputStream()

            if (passphrase.isNotEmpty()) {
                jschKeyPair.writePrivateKey(privOut, passphrase.toByteArray(Charsets.UTF_8))
            } else {
                jschKeyPair.writePrivateKey(privOut)
            }
            jschKeyPair.writePublicKey(pubOut, cleanComment)

            val rawPubBlob = jschKeyPair.publicKeyBlob
            val sha256Fp = if (rawPubBlob != null) {
                HostKeyVerifier.computeSha256Fingerprint(rawPubBlob)
            } else {
                "SHA256:${jschKeyPair.fingerPrint}"
            }
            val md5Fp = if (rawPubBlob != null) {
                HostKeyVerifier.computeMd5Fingerprint(rawPubBlob)
            } else {
                jschKeyPair.fingerPrint ?: ""
            }

            jschKeyPair.dispose()

            val pubString = pubOut.toString(Charsets.UTF_8.name()).trim()
            val privPem = privOut.toString(Charsets.UTF_8.name()).trim()

            if (pubString.isNotEmpty() && privPem.isNotEmpty()) {
                return GeneratedSshKey(
                    type = type,
                    publicKeyOpenSsh = pubString,
                    privateKeyPem = privPem,
                    fingerprintSha256 = sha256Fp,
                    fingerprintMd5 = md5Fp
                )
            }
        } catch (_: Throwable) {
            // Fall back to Java Security KeyPairGenerator if JSch provider lacks algorithm on this API level
        }

        return generateFallbackKeyPair(type, cleanComment)
    }

    /**
     * Inspects an imported private key PEM using JSch KeyPair to extract its OpenSSH public key
     * and SHA-256 fingerprint if possible.
     */
    fun inspectImportedPrivateKey(
        privateKeyPem: String,
        passphrase: String = "",
        comment: String = "imported@kittyssh"
    ): GeneratedSshKey? {
        return try {
            val jsch = JSch()
            val kpair = JschKeyPair.load(
                jsch,
                privateKeyPem.trim().toByteArray(Charsets.UTF_8),
                null
            )
            if (passphrase.isNotEmpty()) {
                kpair.decrypt(passphrase.toByteArray(Charsets.UTF_8))
            }
            val pubOut = ByteArrayOutputStream()
            kpair.writePublicKey(pubOut, comment.ifBlank { "imported@kittyssh" })
            val pubKeyStr = pubOut.toString(Charsets.UTF_8.name()).trim()
            val blob = kpair.publicKeyBlob
            val sha256 = if (blob != null) {
                HostKeyVerifier.computeSha256Fingerprint(blob)
            } else {
                "SHA256:${kpair.fingerPrint}"
            }
            val md5 = if (blob != null) {
                HostKeyVerifier.computeMd5Fingerprint(blob)
            } else ""
            val detectedType = when (kpair.keyType) {
                JschKeyPair.ED25519 -> KeyType.ED25519
                JschKeyPair.ECDSA -> KeyType.ECDSA_256
                else -> KeyType.RSA_2048
            }
            kpair.dispose()
            GeneratedSshKey(
                type = detectedType,
                publicKeyOpenSsh = pubKeyStr,
                privateKeyPem = privateKeyPem.trim(),
                fingerprintSha256 = sha256,
                fingerprintMd5 = md5
            )
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Builds an idempotent remote shell command that configures `~/.ssh` permissions (700)
     * and appends the OpenSSH public key into `~/.ssh/authorized_keys` and/or `~/.ssh/authorized_hosts` (600).
     */
    fun buildAuthorizedKeysInstallCommand(
        publicKeyOpenSsh: String,
        targetMode: AuthorizedFileTarget = AuthorizedFileTarget.BOTH
    ): String {
        val sanitizedKey = publicKeyOpenSsh.trim().replace("'", "'\"'\"'")
        val files = when (targetMode) {
            AuthorizedFileTarget.BOTH -> listOf("~/.ssh/authorized_keys", "~/.ssh/authorized_hosts")
            AuthorizedFileTarget.AUTHORIZED_KEYS_ONLY -> listOf("~/.ssh/authorized_keys")
            AuthorizedFileTarget.AUTHORIZED_HOSTS_ONLY -> listOf("~/.ssh/authorized_hosts")
        }
        val commands = mutableListOf(
            "mkdir -p ~/.ssh",
            "chmod 700 ~/.ssh"
        )
        for (file in files) {
            commands.add("touch $file")
            commands.add("chmod 600 $file")
            commands.add("(grep -qxF '$sanitizedKey' $file || echo '$sanitizedKey' >> $file)")
        }
        commands.add("echo 'KEY_INSTALLED_OK'")
        return commands.joinToString(" && ")
    }

    enum class AuthorizedFileTarget(val label: String, val pathDescription: String) {
        BOTH(
            "Both authorized_keys & authorized_hosts",
            "~/.ssh/authorized_keys + ~/.ssh/authorized_hosts"
        ),
        AUTHORIZED_KEYS_ONLY(
            "Standard OpenSSH (authorized_keys)",
            "~/.ssh/authorized_keys"
        ),
        AUTHORIZED_HOSTS_ONLY(
            "Custom VPS (.ssh/authorized_hosts)",
            "~/.ssh/authorized_hosts"
        )
    }

    private fun generateFallbackKeyPair(type: KeyType, comment: String): GeneratedSshKey {
        val actualAlgorithm = if (type == KeyType.ED25519) "EC" else type.algorithm
        val keyGen = KeyPairGenerator.getInstance(actualAlgorithm)
        if (actualAlgorithm == "EC") {
            val curve = when (type) {
                KeyType.ECDSA_384 -> "secp384r1"
                KeyType.ECDSA_521 -> "secp521r1"
                else -> "secp256r1"
            }
            keyGen.initialize(ECGenParameterSpec(curve))
        } else {
            keyGen.initialize(type.size)
        }
        val keyPair = keyGen.generateKeyPair()

        val (pubString, rawBlob) = encodeOpenSshPublicKey(keyPair, comment)
        val privPem = encodePrivateKeyPem(keyPair)
        val sha256 = HostKeyVerifier.computeSha256Fingerprint(rawBlob)
        val md5 = HostKeyVerifier.computeMd5Fingerprint(rawBlob)

        return GeneratedSshKey(
            type = type,
            publicKeyOpenSsh = pubString,
            privateKeyPem = privPem,
            fingerprintSha256 = sha256,
            fingerprintMd5 = md5
        )
    }

    private fun encodeOpenSshPublicKey(keyPair: KeyPair, comment: String): Pair<String, ByteArray> {
        val pub = keyPair.public
        return when (pub) {
            is RSAPublicKey -> {
                val byteStream = ByteArrayOutputStream()
                val dos = DataOutputStream(byteStream)
                writeSshString(dos, "ssh-rsa".toByteArray(Charsets.UTF_8))
                writeSshMpint(dos, pub.publicExponent.toByteArray())
                writeSshMpint(dos, pub.modulus.toByteArray())
                dos.flush()
                val blob = byteStream.toByteArray()
                val encoded = Base64.encodeToString(blob, Base64.NO_WRAP)
                Pair("ssh-rsa $encoded $comment", blob)
            }
            is ECPublicKey -> {
                val fieldSize = (pub.params.curve.field.fieldSize + 7) / 8
                val curveName = when (fieldSize) {
                    48 -> "nistp384"
                    66 -> "nistp521"
                    else -> "nistp256"
                }
                val keyType = "ecdsa-sha2-$curveName"
                val byteStream = ByteArrayOutputStream()
                val dos = DataOutputStream(byteStream)
                writeSshString(dos, keyType.toByteArray(Charsets.UTF_8))
                writeSshString(dos, curveName.toByteArray(Charsets.UTF_8))
                val x = pub.w.affineX.toByteArray()
                val y = pub.w.affineY.toByteArray()
                val point = ByteArray(1 + fieldSize * 2)
                point[0] = 0x04
                System.arraycopy(
                    x,
                    maxOf(0, x.size - fieldSize),
                    point,
                    1 + maxOf(0, fieldSize - x.size),
                    minOf(fieldSize, x.size)
                )
                System.arraycopy(
                    y,
                    maxOf(0, y.size - fieldSize),
                    point,
                    1 + fieldSize + maxOf(0, fieldSize - y.size),
                    minOf(fieldSize, y.size)
                )
                writeSshString(dos, point)
                dos.flush()
                val blob = byteStream.toByteArray()
                val encoded = Base64.encodeToString(blob, Base64.NO_WRAP)
                Pair("$keyType $encoded $comment", blob)
            }
            else -> {
                val blob = pub.encoded
                val encoded = Base64.encodeToString(blob, Base64.NO_WRAP)
                Pair("ssh-ed25519 $encoded $comment", blob)
            }
        }
    }

    private fun writeSshString(dos: DataOutputStream, bytes: ByteArray) {
        dos.writeInt(bytes.size)
        dos.write(bytes)
    }

    private fun writeSshMpint(dos: DataOutputStream, bytes: ByteArray) {
        dos.writeInt(bytes.size)
        dos.write(bytes)
    }

    private fun encodePrivateKeyPem(keyPair: KeyPair): String {
        val base64 = Base64.encodeToString(keyPair.private.encoded, Base64.DEFAULT)
        val header = "-----BEGIN PRIVATE KEY-----\n"
        val footer = "-----END PRIVATE KEY-----"
        return header + base64.trim() + "\n" + footer
    }
}


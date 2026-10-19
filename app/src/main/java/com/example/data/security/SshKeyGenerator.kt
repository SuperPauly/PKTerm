package com.example.data.security

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey

/**
 * Generates cryptographic key pairs on device and encodes OpenSSH public key format
 */
object SshKeyGenerator {

    enum class KeyType(val label: String, val algorithm: String, val size: Int) {
        RSA_2048("RSA 2048-bit", "RSA", 2048),
        RSA_4096("RSA 4096-bit", "RSA", 4096),
        ECDSA_256("ECDSA P-256", "EC", 256),
        ECDSA_384("ECDSA P-384", "EC", 384)
    }

    data class GeneratedSshKey(
        val type: KeyType,
        val publicKeyOpenSsh: String,
        val privateKeyPem: String,
        val fingerprintSha256: String
    )

    fun generateKeyPair(type: KeyType, comment: String = "kittyssh@android"): GeneratedSshKey {
        val keyGen = KeyPairGenerator.getInstance(type.algorithm)
        if (type.algorithm == "EC") {
            keyGen.initialize(type.size)
        } else {
            keyGen.initialize(type.size)
        }
        val keyPair = keyGen.generateKeyPair()

        val pubString = encodeOpenSshPublicKey(keyPair, comment)
        val privPem = encodePrivateKeyPem(keyPair)
        val fingerprint = computeFingerprint(keyPair)

        return GeneratedSshKey(
            type = type,
            publicKeyOpenSsh = pubString,
            privateKeyPem = privPem,
            fingerprintSha256 = fingerprint
        )
    }

    private fun encodeOpenSshPublicKey(keyPair: KeyPair, comment: String): String {
        val pub = keyPair.public
        return when (pub) {
            is RSAPublicKey -> {
                val byteStream = ByteArrayOutputStream()
                val dos = DataOutputStream(byteStream)
                writeSshString(dos, "ssh-rsa".toByteArray())
                writeSshMpint(dos, pub.publicExponent.toByteArray())
                writeSshMpint(dos, pub.modulus.toByteArray())
                dos.flush()
                val encoded = Base64.encodeToString(byteStream.toByteArray(), Base64.NO_WRAP)
                "ssh-rsa $encoded $comment"
            }
            is ECPublicKey -> {
                val curveName = "nistp256"
                val keyType = "ecdsa-sha2-$curveName"
                val byteStream = ByteArrayOutputStream()
                val dos = DataOutputStream(byteStream)
                writeSshString(dos, keyType.toByteArray())
                writeSshString(dos, curveName.toByteArray())
                // Point encoding (uncompressed 0x04 + X + Y)
                val x = pub.w.affineX.toByteArray()
                val y = pub.w.affineY.toByteArray()
                val point = ByteArray(1 + 32 + 32)
                point[0] = 0x04
                System.arraycopy(x, Math.max(0, x.size - 32), point, 1 + Math.max(0, 32 - x.size), Math.min(32, x.size))
                System.arraycopy(y, Math.max(0, y.size - 32), point, 33 + Math.max(0, 32 - y.size), Math.min(32, y.size))
                writeSshString(dos, point)
                dos.flush()
                val encoded = Base64.encodeToString(byteStream.toByteArray(), Base64.NO_WRAP)
                "$keyType $encoded $comment"
            }
            else -> {
                val encoded = Base64.encodeToString(pub.encoded, Base64.NO_WRAP)
                "ssh-key $encoded $comment"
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

    private fun computeFingerprint(keyPair: KeyPair): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val digest = md.digest(keyPair.public.encoded)
        val hex = digest.take(8).joinToString(":") { String.format("%02x", it) }
        return "SHA256:$hex..."
    }
}

package com.example.data.security

import com.example.core.contracts.Outcome
import com.example.core.contracts.VaultError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

class KeystoreManagerTest {

    @Test
    fun `encrypt and decrypt round-trip preserves secret payload`() {
        val vault = testVault()
        val secret = "-----BEGIN OPENSSH PRIVATE KEY-----\nabcdef123456\n-----END OPENSSH PRIVATE KEY-----"

        val encrypted = vault.encrypt(secret)
        assertTrue(encrypted is Outcome.Ok)
        val ciphertext = (encrypted as Outcome.Ok).value
        assertNotEquals(secret, ciphertext)
        assertTrue(KeystoreManager.formatEncryptedEnvelopePreview(ciphertext).startsWith("AES-256-GCM["))

        val decrypted = vault.decrypt(ciphertext)
        assertEquals(Outcome.Ok(secret), decrypted)
    }

    @Test
    fun `encrypt returns Ok empty string for empty input and decrypt preserves absent credential`() {
        val vault = testVault()

        assertEquals(Outcome.Ok(""), vault.encrypt(""))
        assertEquals(Outcome.Ok(""), vault.decrypt(""))
    }

    @Test
    fun `keystore unavailable returns KeystoreUnavailable without volatile fallback`() {
        val envelope = (testVault().encrypt("fixture") as Outcome.Ok).value
        assertEquals(Outcome.Err(VaultError.KeystoreUnavailable), KeystoreManager.encrypt("fixture"))
        assertEquals(Outcome.Err(VaultError.KeystoreUnavailable), KeystoreManager.decrypt(envelope))
    }

    @Test
    fun `encrypt failure returns EncryptionFailed and never leaks plaintext`() {
        val invalidAlgorithmKey = SecretKeySpec(byteArrayOf(1, 2, 3, 4), "InvalidAlg")
        val failingVault = testVault(invalidAlgorithmKey)
        val secret = "super-sensitive-password"

        val outcome = failingVault.encrypt(secret)
        assertEquals(Outcome.Err(VaultError.EncryptionFailed), outcome)
        assertFalse(outcome.toString().contains(secret))
    }

    @Test
    fun `decrypt rejects malformed or corrupted ciphertext`() {
        val vault = testVault()
        val encrypted = (vault.encrypt("hello-vault") as Outcome.Ok).value

        assertEquals(Outcome.Err(VaultError.InvalidCiphertext), vault.decrypt("plain-text-without-separator"))
        assertEquals(Outcome.Err(VaultError.InvalidCiphertext), vault.decrypt("not_base64:!!!"))

        val parts = encrypted.split(":")
        val cipherBytes = Base64.decode(parts[1])
        cipherBytes[0] = (cipherBytes[0].toInt() xor 0xFF).toByte()
        val tampered = "${parts[0]}:${Base64.encode(cipherBytes)}"
        assertEquals(Outcome.Err(VaultError.DecryptionFailed), vault.decrypt(tampered))

        val otherKeyVault = testVault()
        assertEquals(Outcome.Err(VaultError.DecryptionFailed), otherKeyVault.decrypt(encrypted))
    }

    @Test
    fun `decrypt preserves compatibility with existing IV colon ciphertext format`() {
        val key = testAesKey()
        val vault = testVault(key)
        val secret = "legacy-android-keystore-secret"

        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
        val ciphertext = cipher.doFinal(secret.toByteArray(Charsets.UTF_8))
        val legacyPayload = "${Base64.encode(cipher.iv)}:${Base64.encode(ciphertext)}"

        assertEquals(Outcome.Ok(secret), vault.decrypt(legacyPayload))
    }
}

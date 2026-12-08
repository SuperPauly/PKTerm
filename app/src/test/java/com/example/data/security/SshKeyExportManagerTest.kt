package com.example.data.security

import android.util.Base64
import com.example.core.contracts.Outcome
import com.example.data.model.SshAuthType
import com.example.data.model.SshHost
import com.example.data.model.SshKeyEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SshKeyExportManagerTest {

    private val samplePem = listOf(
        "-----BEGIN " + "OPENSSH " + "PRIVATE " + "KEY-----",
        "b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAAAMwAAAAtzc2gtZW",
        "QyNTUxOQAAACBtestKeyExportV3RegressionPayloadData1234567890abcdef==",
        "-----END " + "OPENSSH " + "PRIVATE " + "KEY-----"
    ).joinToString("\n")

    private val samplePublicKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITestExportV3 prod@pkterm"

    private val vault = testVault()

    private fun createKeyEntity(name: String = "prod_ed25519"): SshKeyEntity = SshKeyEntity(
        id = "key-id-1",
        name = name,
        keyType = "Ed25519 (256-bit)",
        publicKey = samplePublicKey,
        encryptedPrivateKey = (vault.encrypt(samplePem) as Outcome.Ok).value,
        fingerprint = "SHA256:testFp1",
        hasPassphrase = false
    )

    private fun createHost(): SshHost = SshHost(
        id = "host-id-1",
        label = "Prod Bastion",
        host = "198.51.100.10",
        port = 2222,
        username = "deploy",
        authType = SshAuthType.PRIVATE_KEY,
        encryptedSecret = "",
        keyId = "key-id-1"
    )

    private fun encryptLegacyPayload(
        plaintext: String,
        passphrase: String,
        iterations: Int = SshKeyExportManager.LEGACY_PBKDF2_ITERATIONS
    ): Triple<String, String, String> {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val keySpec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        val secretBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(keySpec).encoded
        keySpec.clearPassword()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(secretBytes, "AES"), GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Triple(
            Base64.encodeToString(salt, Base64.NO_WRAP),
            Base64.encodeToString(iv, Base64.NO_WRAP),
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        )
    }

    @Test
    fun `v3 JSON bundle export emits version 3 with 600000 PBKDF2 iterations and round trips`() = runBlocking {
        val key = createKeyEntity()
        val host = createHost()
        val passphrase = "StrongV3BundlePass!"

        val bundleJson = SshKeyExportManager.exportKeyBundleJsonAsync(
            keys = listOf(key),
            hosts = listOf(host),
            exportPassphrase = passphrase,
            decryptSecret = vault::decrypt
        )

        val root = JSONObject(bundleJson)
        assertEquals(SshKeyExportManager.BUNDLE_FORMAT_ID, root.getString("format"))
        assertEquals(3, root.getInt("version"))
        assertTrue(root.getBoolean("encrypted"))
        assertEquals("PBKDF2WithHmacSHA256", root.getString("kdf"))
        assertEquals(600_000, root.getInt("iterations"))
        assertFalse(bundleJson.contains("b3BlbnNzaC1rZXktdjE"))

        val restored = SshKeyExportManager.parseImportPayloadWithHostsAsync(
            rawPayload = bundleJson,
            passphrase = passphrase,
            encryptSecret = vault::encrypt
        )
        assertEquals(1, restored.keys.size)
        assertEquals(key.id, restored.keys[0].id)
        assertEquals(key.name, restored.keys[0].name)
        assertEquals(samplePem, restored.keys[0].privateKeyPem)
        assertEquals(1, restored.hosts.size)
        assertEquals(host.host, restored.hosts[0].host)
        assertEquals(host.port, restored.hosts[0].port)
    }

    @Test
    fun `v3 encrypted single PEM emits version 3 with 600000 iterations and round trips`() = runBlocking {
        val key = createKeyEntity()
        val passphrase = "SinglePemV3Pass!"

        val armoredPem = SshKeyExportManager.exportSingleKeyPemAsync(
            keyEntity = key,
            exportPassphrase = passphrase,
            decryptSecret = vault::decrypt
        )
        assertTrue(SshKeyExportManager.isEncryptedPemBlock(armoredPem))

        val base64Body = armoredPem
            .substringAfter(SshKeyExportManager.ENCRYPTED_PEM_HEADER)
            .substringBefore(SshKeyExportManager.ENCRYPTED_PEM_FOOTER)
            .trim()
        val envelope = JSONObject(String(Base64.decode(base64Body, Base64.DEFAULT), Charsets.UTF_8))
        assertEquals(3, envelope.getInt("version"))
        assertEquals("PBKDF2WithHmacSHA256", envelope.getString("kdf"))
        assertEquals(600_000, envelope.getInt("iterations"))

        val restored = SshKeyExportManager.parseImportPayloadWithHostsAsync(
            rawPayload = armoredPem,
            passphrase = passphrase,
            encryptSecret = vault::encrypt
        ).keys
        assertEquals(1, restored.size)
        assertEquals(key.name, restored[0].name)
        assertEquals(samplePem, restored[0].privateKeyPem)
    }

    @Test
    fun `legacy v2 encrypted JSON bundle imports cleanly`() = runBlocking {
        val passphrase = "LegacyV2Pass!"
        val innerPayload = JSONObject().apply {
            put(
                "keys",
                JSONArray().put(
                    JSONObject().apply {
                        put("id", "legacy-v2-key")
                        put("name", "legacy_v2")
                        put("keyType", "Ed25519 (256-bit)")
                        put("publicKey", samplePublicKey)
                        put("privateKeyPem", samplePem)
                        put("fingerprint", "SHA256:legacyV2")
                        put("hasPassphrase", false)
                    }
                )
            )
            put(
                "hosts",
                JSONArray().put(
                    JSONObject().apply {
                        put("id", "legacy-v2-host")
                        put("label", "Legacy V2 Server")
                        put("host", "203.0.113.20")
                        put("port", 22)
                        put("username", "admin")
                        put("authType", SshAuthType.PRIVATE_KEY.name)
                    }
                )
            )
        }.toString()

        val (salt, iv, ciphertext) = encryptLegacyPayload(innerPayload, passphrase, iterations = 65_536)
        val v2Bundle = JSONObject().apply {
            put("format", SshKeyExportManager.BUNDLE_FORMAT_ID)
            put("version", 2)
            put("encrypted", true)
            put("kdf", "PBKDF2WithHmacSHA256")
            put("iterations", 65_536)
            put("salt", salt)
            put("iv", iv)
            put("ciphertext", ciphertext)
        }.toString()

        val restored = SshKeyExportManager.parseImportPayloadWithHostsAsync(
            rawPayload = v2Bundle,
            passphrase = passphrase,
            encryptSecret = vault::encrypt
        )
        assertEquals(1, restored.keys.size)
        assertEquals("legacy_v2", restored.keys[0].name)
        assertEquals(samplePem, restored.keys[0].privateKeyPem)
        assertEquals(1, restored.hosts.size)
        assertEquals("203.0.113.20", restored.hosts[0].host)
    }

    @Test
    fun `legacy v1 encrypted JSON bundle with key array payload imports cleanly`() = runBlocking {
        val passphrase = "LegacyV1Pass!"
        val innerKeysArray = JSONArray().put(
            JSONObject().apply {
                put("id", "legacy-v1-key")
                put("name", "legacy_v1")
                put("keyType", "Ed25519 (256-bit)")
                put("publicKey", samplePublicKey)
                put("privateKeyPem", samplePem)
                put("fingerprint", "SHA256:legacyV1")
                put("hasPassphrase", false)
            }
        ).toString()

        val (salt, iv, ciphertext) = encryptLegacyPayload(innerKeysArray, passphrase, iterations = 65_536)
        val v1Bundle = JSONObject().apply {
            put("format", SshKeyExportManager.BUNDLE_FORMAT_ID)
            put("version", 1)
            put("encrypted", true)
            put("salt", salt)
            put("iv", iv)
            put("ciphertext", ciphertext)
        }.toString()

        val restored = SshKeyExportManager.parseImportPayloadWithHostsAsync(
            rawPayload = v1Bundle,
            passphrase = passphrase,
            encryptSecret = vault::encrypt
        )
        assertEquals(1, restored.keys.size)
        assertEquals("legacy_v1", restored.keys[0].name)
        assertEquals(samplePem, restored.keys[0].privateKeyPem)
        assertTrue(restored.hosts.isEmpty())
    }

    @Test
    fun `legacy v2 encrypted single PEM without version marker imports cleanly`() = runBlocking {
        val passphrase = "LegacySinglePemPass!"
        val metaJson = JSONObject().apply {
            put("id", "legacy-pem-id")
            put("name", "legacy_single_pem")
            put("keyType", "Ed25519 (256-bit)")
            put("publicKey", samplePublicKey)
            put("privateKeyPem", samplePem)
            put("fingerprint", "SHA256:legacyPem")
            put("hasPassphrase", false)
        }.toString()
        val (salt, iv, ciphertext) = encryptLegacyPayload(metaJson, passphrase, iterations = 65_536)
        val legacyEnvelope = JSONObject().apply {
            put("iterations", 65_536)
            put("salt", salt)
            put("iv", iv)
            put("ciphertext", ciphertext)
        }.toString()
        val armored = buildString {
            append(SshKeyExportManager.ENCRYPTED_PEM_HEADER)
            append("\n")
            append(Base64.encodeToString(legacyEnvelope.toByteArray(Charsets.UTF_8), Base64.DEFAULT).trim())
            append("\n")
            append(SshKeyExportManager.ENCRYPTED_PEM_FOOTER)
        }

        val restored = SshKeyExportManager.parseImportPayloadWithHostsAsync(
            rawPayload = armored,
            passphrase = passphrase,
            encryptSecret = vault::encrypt
        ).keys
        assertEquals(1, restored.size)
        assertEquals("legacy_single_pem", restored[0].name)
        assertEquals(samplePem, restored[0].privateKeyPem)
    }

    @Test
    fun `wrong passphrase is rejected for v3 bundle and encrypted PEM`() {
        val key = createKeyEntity()
        val bundleJson = SshKeyExportManager.exportKeyBundleJson(
            keys = listOf(key),
            exportPassphrase = "CorrectPassphrase123",
            decryptSecret = vault::decrypt
        )
        assertThrows(IllegalArgumentException::class.java) {
            SshKeyExportManager.parseImportPayloadWithHosts(
                rawPayload = bundleJson,
                passphrase = "WrongPassphrase123",
                encryptSecret = vault::encrypt
            )
        }

        val armoredPem = SshKeyExportManager.exportSingleKeyPem(
            keyEntity = key,
            exportPassphrase = "CorrectPassphrase123",
            decryptSecret = vault::decrypt
        )
        assertThrows(IllegalArgumentException::class.java) {
            SshKeyExportManager.parseImportPayload(
                rawPayload = armoredPem,
                passphrase = "WrongPassphrase123"
            )
        }
    }

    @Test
    fun `tampered ciphertext and downgraded v3 iterations are rejected`() {
        val key = createKeyEntity()
        val passphrase = "IntegrityCheckPass!"
        val bundleJson = SshKeyExportManager.exportKeyBundleJson(
            keys = listOf(key),
            exportPassphrase = passphrase,
            decryptSecret = vault::decrypt
        )

        // 1. Flip a byte in ciphertext (breaks AES-GCM authentication tag)
        val tamperedCipherObj = JSONObject(bundleJson)
        val cipherBytes = Base64.decode(tamperedCipherObj.getString("ciphertext"), Base64.NO_WRAP)
        cipherBytes[0] = (cipherBytes[0].toInt() xor 0xFF).toByte()
        tamperedCipherObj.put("ciphertext", Base64.encodeToString(cipherBytes, Base64.NO_WRAP))
        assertThrows(IllegalArgumentException::class.java) {
            SshKeyExportManager.parseImportPayloadWithHosts(
                rawPayload = tamperedCipherObj.toString(),
                passphrase = passphrase
            )
        }

        // 2. Reject v3 bundle with downgraded iteration count
        val downgradedV3 = JSONObject(bundleJson).apply {
            put("iterations", 65_536)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SshKeyExportManager.parseImportPayloadWithHosts(
                rawPayload = downgradedV3.toString(),
                passphrase = passphrase
            )
        }

        // 3. Reject v3 bundle missing explicit iterations field
        val missingIterationsV3 = JSONObject(bundleJson).apply {
            remove("iterations")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SshKeyExportManager.parseImportPayloadWithHosts(
                rawPayload = missingIterationsV3.toString(),
                passphrase = passphrase
            )
        }
    }

    @Test
    fun `async export and import dispatch PBKDF2 work through provided background dispatcher`() = runBlocking {
        val dispatched = AtomicBoolean(false)
        val trackingDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatched.set(true)
                Dispatchers.Default.dispatch(context, block)
            }
        }

        val key = createKeyEntity()
        val bundle = SshKeyExportManager.exportKeyBundleJsonAsync(
            keys = listOf(key),
            exportPassphrase = "OffMainThreadPass!",
            dispatcher = trackingDispatcher,
            decryptSecret = vault::decrypt
        )
        assertTrue("Expected exportKeyBundleJsonAsync to dispatch off caller thread", dispatched.get())

        dispatched.set(false)
        val restored = SshKeyExportManager.parseImportPayloadWithHostsAsync(
            rawPayload = bundle,
            passphrase = "OffMainThreadPass!",
            dispatcher = trackingDispatcher,
            encryptSecret = vault::encrypt
        )
        assertTrue("Expected parseImportPayloadWithHostsAsync to dispatch off caller thread", dispatched.get())
        assertEquals(1, restored.keys.size)
    }
}

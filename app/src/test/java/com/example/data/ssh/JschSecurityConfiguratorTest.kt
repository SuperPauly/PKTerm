package com.example.data.ssh

import com.example.core.contracts.SshSecurityProfile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.Security

class JschSecurityConfiguratorTest {
    @Test
    fun `properties map all selected algorithms and scope implementation checks`() {
        SshSecurityProfile.entries.forEach { profile ->
            val properties = JschSecurityConfigurator.properties(profile)
            listOf("kex", "cipher.c2s", "cipher.s2c", "mac.c2s", "mac.s2c", "server_host_key", "PubkeyAcceptedAlgorithms", "CheckKexes", "CheckCiphers", "CheckMacs", "CheckSignatures").forEach {
                assertTrue(properties.getProperty(it).isNotEmpty())
            }
            assertEquals("yes", properties.getProperty("enable_server_sig_algs"))
            assertEquals("none", properties.getProperty("compression.c2s"))
            assertEquals("none", properties.getProperty("compression.s2c"))
        }
    }

    @Test
    fun `configuration does not mutate global JCA providers`() {
        val before = Security.getProviders().map { it.name }
        SshSecurityProfile.entries.forEach(JschSecurityConfigurator::properties)
        assertEquals(before, Security.getProviders().map { it.name })
    }

    @Test
    fun `failure diagnostic contains no supplied credentials`() {
        val password = "hidden-password"
        val diagnostic = JschSecurityConfigurator.formatFailure(
            SshSecurityProfile.STRICT_PQ_MODERN,
            "SSH-2.0-server",
            IllegalArgumentException("credential=$password")
        )
        assertTrue(diagnostic.contains("STRICT_PQ_MODERN"))
        assertTrue(diagnostic.contains("IllegalArgumentException"))
        assertFalse(diagnostic.contains(password))
    }

    @Test
    fun `mlkem768 encapsulate decapsulate round trip yields matching secret without provider changes`() {
        val before = Security.getProviders().map { it.name }
        val kem = com.jcraft.jsch.bc.MLKEM768()
        kem.init()
        val recipientPublic = kem.getPublicKey()
        // Use BC's generator against the recipient's encoded public key to emulate the peer.
        val decoded = org.bouncycastle.crypto.params.MLKEMPublicKeyParameters(
            org.bouncycastle.crypto.params.MLKEMParameters.ml_kem_768,
            recipientPublic
        )
        val generator = org.bouncycastle.crypto.kems.MLKEMGenerator(java.security.SecureRandom())
        val withEncapsulation = generator.generateEncapsulated(decoded)
        val senderSecret = withEncapsulation.secret
        val encapsulation = withEncapsulation.encapsulation
        assertTrue(senderSecret.isNotEmpty())
        val recipientSecret = kem.decapsulate(encapsulation)
        assertTrue(recipientSecret.isNotEmpty())
        assertArrayEquals(senderSecret, recipientSecret)
        assertEquals(before, Security.getProviders().map { it.name })
    }

    @Test
    fun `mlkem1024 encapsulate decapsulate round trip yields matching secret without provider changes`() {
        val before = Security.getProviders().map { it.name }
        val kem = com.jcraft.jsch.bc.MLKEM1024()
        kem.init()
        val decoded = org.bouncycastle.crypto.params.MLKEMPublicKeyParameters(
            org.bouncycastle.crypto.params.MLKEMParameters.ml_kem_1024,
            kem.getPublicKey()
        )
        val withEncapsulation = org.bouncycastle.crypto.kems.MLKEMGenerator(java.security.SecureRandom())
            .generateEncapsulated(decoded)
        val recipientSecret = kem.decapsulate(withEncapsulation.encapsulation)
        assertTrue(withEncapsulation.secret.isNotEmpty())
        assertArrayEquals(withEncapsulation.secret, recipientSecret)
        assertEquals(before, Security.getProviders().map { it.name })
    }

    @Test
    fun `sntrup761 encapsulate decapsulate round trip yields matching secret without provider changes`() {
        val before = Security.getProviders().map { it.name }
        val kem = com.jcraft.jsch.bc.SNTRUP761()
        kem.init()
        val decoded = org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimePublicKeyParameters(
            org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeParameters.sntrup761,
            kem.getPublicKey()
        )
        val withEncapsulation = org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeKEMGenerator(java.security.SecureRandom())
            .generateEncapsulated(decoded)
        val recipientSecret = kem.decapsulate(withEncapsulation.encapsulation)
        assertTrue(withEncapsulation.secret.isNotEmpty())
        assertArrayEquals(withEncapsulation.secret, recipientSecret)
        assertEquals(before, Security.getProviders().map { it.name })
    }

    @Test
    fun `xdh x25519 agreement round trip yields matching shared secret`() {
        val client = com.jcraft.jsch.bc.XDH()
        val server = com.jcraft.jsch.bc.XDH()
        client.init("X25519", 32)
        server.init("X25519", 32)
        assertTrue(client.validate(server.getQ()))
        assertTrue(server.validate(client.getQ()))
        val clientSecret = client.getSecret(server.getQ())
        val serverSecret = server.getSecret(client.getQ())
        assertTrue(clientSecret.isNotEmpty())
        assertArrayEquals(clientSecret, serverSecret)
    }

    @Test
    fun `configured algorithms resolve on a real JSch session without dropping PQ kex`() {
        val jsch = com.jcraft.jsch.JSch()
        val session = jsch.getSession("user", "localhost", 22)
        session.setConfig(JschSecurityConfigurator.properties(SshSecurityProfile.STRICT_PQ_MODERN))
        val kex = session.getConfig("kex").split(",")
        val ciphers = session.getConfig("cipher.c2s").split(",")
        val macs = session.getConfig("mac.c2s").split(",")
        val hostKeys = session.getConfig("server_host_key").split(",")
        assertTrue(kex.contains("mlkem768x25519-sha256"))
        assertTrue(kex.contains("curve25519-sha256"))
        assertTrue(kex.contains("sntrup761x25519-sha512@openssh.com"))
        assertTrue(ciphers.contains("chacha20-poly1305@openssh.com"))
        assertTrue(macs.contains("hmac-sha2-512-etm@openssh.com"))
        assertTrue(hostKeys.contains("ssh-ed25519"))
        // No algorithm may have been silently stripped by the config checks.
        assertEquals(JschSecurityConfigurator.properties(SshSecurityProfile.STRICT_PQ_MODERN).getProperty("kex"), session.getConfig("kex"))
        assertEquals(JschSecurityConfigurator.properties(SshSecurityProfile.STRICT_PQ_MODERN).getProperty("server_host_key"), session.getConfig("server_host_key"))
        // The lightweight bindings must be wired to BC classes that load on this JVM.
        assertEquals("com.jcraft.jsch.bc.MLKEM768", session.getConfig("mlkem768"))
        assertEquals("com.jcraft.jsch.bc.XDH", session.getConfig("xdh"))
        assertEquals("com.jcraft.jsch.bc.SignatureEd25519", session.getConfig("ssh-ed25519"))
        Class.forName(session.getConfig("mlkem768")).getDeclaredConstructor().newInstance()
        Class.forName(session.getConfig("sntrup761")).getDeclaredConstructor().newInstance()
        Class.forName(session.getConfig("xdh")).getDeclaredConstructor().newInstance()
        Class.forName(session.getConfig("ssh-ed25519")).getDeclaredConstructor().newInstance()
    }
}

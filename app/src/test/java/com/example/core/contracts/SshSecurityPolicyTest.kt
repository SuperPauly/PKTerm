package com.example.core.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SshSecurityPolicyTest {
    @Test
    fun `strict profile has ordered modern algorithms and Dropbear overlap`() {
        val spec = SshSecurityPolicy.specFor(SshSecurityProfile.STRICT_PQ_MODERN)
        assertEquals(listOf("mlkem768x25519-sha256", "sntrup761x25519-sha512@openssh.com", "sntrup761x25519-sha512", "curve25519-sha256", "curve25519-sha256@libssh.org"), spec.kexAlgorithms)
        assertEquals(listOf("chacha20-poly1305@openssh.com", "aes256-gcm@openssh.com", "aes128-gcm@openssh.com"), spec.ciphers)
        assertTrue(spec.kexAlgorithms.contains("curve25519-sha256"))
        assertTrue(spec.ciphers.contains("chacha20-poly1305@openssh.com"))
        assertTrue(spec.hostKeyAlgorithms.contains("ssh-ed25519"))
    }

    @Test
    fun `profiles exclude prohibited algorithms`() {
        SshSecurityProfile.entries.forEach { profile ->
            val spec = SshSecurityPolicy.specFor(profile)
            (spec.kexAlgorithms + spec.ciphers + spec.macs + spec.hostKeyAlgorithms + spec.pubkeyAcceptedAlgorithms).forEach { algorithm ->
                assertFalse(algorithm.contains("ssh-dss"))
                assertFalse(algorithm.contains("ssh-rsa"))
                assertFalse(algorithm.contains("sha1"))
                assertFalse(algorithm.contains("cbc"))
                assertFalse(algorithm == "diffie-hellman-group1-sha1")
            }
        }
    }

    @Test
    fun `fallback appends only listed legacy options and PQ detection is precise`() {
        val strict = SshSecurityPolicy.specFor(SshSecurityProfile.STRICT_PQ_MODERN)
        val fallback = SshSecurityPolicy.specFor(SshSecurityProfile.COMPATIBILITY_FALLBACK)
        assertEquals(strict.kexAlgorithms, fallback.kexAlgorithms.take(strict.kexAlgorithms.size))
        assertEquals(strict.ciphers, fallback.ciphers.take(strict.ciphers.size))
        assertTrue(SshSecurityPolicy.isPostQuantumKex("mlkem768x25519-sha256"))
        assertTrue(SshSecurityPolicy.isPostQuantumKex("sntrup761x25519-sha512"))
        assertFalse(SshSecurityPolicy.isPostQuantumKex("curve25519-sha256"))
        assertFalse(SshSecurityPolicy.isPostQuantumKex(null))
    }
}

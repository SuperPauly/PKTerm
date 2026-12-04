package com.example.data.ssh

import com.example.core.contracts.SshSecurityProfile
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
}

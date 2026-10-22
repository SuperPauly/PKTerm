package com.example

import com.example.data.security.SshKeyGenerator
import com.jcraft.jsch.JSch
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExampleUnitTest {
    @Test
    fun testJschKeyGenerationAndIdentityLoading() {
        val jsch = JSch()
        assertNotNull(jsch.hostKeyRepository)

        val ed25519Key = SshKeyGenerator.generateKeyPair(
            type = SshKeyGenerator.KeyType.ED25519,
            comment = "vps@kittyssh"
        )
        assertTrue(ed25519Key.publicKeyOpenSsh.contains("vps@kittyssh"))
        assertTrue(ed25519Key.privateKeyPem.contains("PRIVATE KEY"))
        assertTrue(ed25519Key.fingerprintSha256.startsWith("SHA256:"))

        // Verify JSch can load the generated private & public key for authentication
        jsch.addIdentity(
            "test-ed25519",
            ed25519Key.privateKeyPem.toByteArray(Charsets.UTF_8),
            ed25519Key.publicKeyOpenSsh.toByteArray(Charsets.UTF_8),
            null
        )
        assertTrue(jsch.identityNames.contains("test-ed25519"))

        // Verify authorized_hosts & authorized_keys deployment command builder
        val installCmd = SshKeyGenerator.buildAuthorizedKeysInstallCommand(
            publicKeyOpenSsh = ed25519Key.publicKeyOpenSsh,
            targetMode = SshKeyGenerator.AuthorizedFileTarget.BOTH
        )
        assertTrue(installCmd.contains("~/.ssh/authorized_keys"))
        assertTrue(installCmd.contains("~/.ssh/authorized_hosts"))
        assertTrue(installCmd.contains("chmod 700 ~/.ssh"))
        assertTrue(installCmd.contains("chmod 600"))
    }
}


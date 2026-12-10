package com.example.feature.sshvault

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SshVaultReducerTest {
    @Test
    fun `unreadable secret cannot be overwritten with a blank value`() {
        val initial = SshVaultState(requiresReplacement = true)
        assertFalse(initial.canSave)
        val edited = SshVaultReducer.reduce(initial, SshVaultEvent.SecretEdited(hasValue = true))
        assertTrue(edited.canSave)
        assertFalse(SshVaultReducer.reduce(edited, SshVaultEvent.SecretEdited(hasValue = false)).canSave)
    }
}

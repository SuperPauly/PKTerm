package com.example.feature.sshvault

object SshVaultReducer {
    fun reduce(state: SshVaultState, event: SshVaultEvent): SshVaultState = when (event) {
        is SshVaultEvent.SecretEdited -> state.copy(hasValue = event.hasValue)
    }
}

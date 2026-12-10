package com.example.feature.sshvault

data class SshVaultState(val requiresReplacement: Boolean, val hasValue: Boolean = false) {
    val canSave: Boolean get() = !requiresReplacement || hasValue
}

sealed interface SshVaultEvent {
    data class SecretEdited(val hasValue: Boolean) : SshVaultEvent
}

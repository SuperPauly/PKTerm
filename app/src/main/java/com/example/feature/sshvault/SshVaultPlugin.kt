package com.example.feature.sshvault

import com.example.core.contracts.FeatureContribution
import com.example.core.contracts.FeatureId
import com.example.core.contracts.SurfaceKind
import com.example.core.contracts.SurfaceSpec

object SshVaultPlugin : FeatureContribution {
    override val featureId = FeatureId("ssh-vault")
    override val displayName = "SSH vault"
    override val surfaces = listOf(SurfaceSpec(SurfaceKind.VAULT, displayName))
}

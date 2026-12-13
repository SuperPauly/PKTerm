package com.example.feature.workspace

import com.example.core.contracts.FeatureContribution
import com.example.core.contracts.FeatureId

object WorkspacePlugin : FeatureContribution {
    override val featureId = FeatureId("workspace")
    override val displayName = "Workspace"
}

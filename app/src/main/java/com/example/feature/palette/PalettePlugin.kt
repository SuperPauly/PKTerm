package com.example.feature.palette

import com.example.core.contracts.CommandSpec
import com.example.core.contracts.FeatureContribution
import com.example.core.contracts.FeatureId

class PalettePlugin(override val commands: List<CommandSpec>) : FeatureContribution {
    override val featureId = FeatureId("palette")
    override val displayName = "Command palette"
}

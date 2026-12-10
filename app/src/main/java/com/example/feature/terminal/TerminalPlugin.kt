package com.example.feature.terminal

import com.example.core.contracts.FeatureContribution
import com.example.core.contracts.FeatureId
import com.example.core.contracts.SurfaceKind
import com.example.core.contracts.SurfaceSpec

object TerminalPlugin : FeatureContribution {
    override val featureId = FeatureId("terminal")
    override val displayName = "Terminal"
    override val surfaces = listOf(SurfaceSpec(kind = SurfaceKind.TERMINAL, title = displayName))
}

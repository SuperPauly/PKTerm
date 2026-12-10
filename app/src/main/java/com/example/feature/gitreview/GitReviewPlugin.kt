package com.example.feature.gitreview

import com.example.core.contracts.FeatureContribution
import com.example.core.contracts.FeatureId
import com.example.core.contracts.SurfaceKind
import com.example.core.contracts.SurfaceSpec

object GitReviewPlugin : FeatureContribution {
    override val featureId = FeatureId("git-review")
    override val displayName = "Git review"
    override val surfaces = listOf(SurfaceSpec(SurfaceKind.GIT_REVIEW, displayName))
}

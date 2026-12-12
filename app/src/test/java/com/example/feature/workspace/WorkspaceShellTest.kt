package com.example.feature.workspace

import com.example.core.contracts.FeatureContribution
import com.example.core.contracts.FeatureId
import com.example.core.contracts.SurfaceKind
import com.example.core.contracts.SurfaceSpec
import com.example.core.runtime.buildAppContributions
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceShellTest {
    private val fake = object : FeatureContribution {
        override val featureId = FeatureId("fake")
        override val displayName = "Fake"
        override val surfaces = listOf(
            SurfaceSpec(SurfaceKind.TERMINAL, "Terminal", pinToArtifactBar = true),
            SurfaceSpec(SurfaceKind.EDITOR, "Editor"),
        )
    }

    private fun shell() = WorkspaceShell(buildAppContributions(listOf(fake, WorkspacePlugin)))

    @Test
    fun `shell seeds surfaces and pins from registry`() {
        val state = shell().state.value

        assertEquals(listOf(SurfaceKind.TERMINAL, SurfaceKind.EDITOR), state.surfaces)
        assertEquals(listOf(SurfaceKind.TERMINAL), state.pinned)
        assertEquals(SurfaceKind.TERMINAL, state.focused)
    }

    @Test
    fun `dispatch folds events into state flow`() {
        val shell = shell()

        shell.dispatch(WorkspaceEvent.WidthChanged(700))
        shell.dispatch(WorkspaceEvent.Focus(SurfaceKind.EDITOR))

        assertEquals(listOf(SurfaceKind.EDITOR, SurfaceKind.TERMINAL), shell.state.value.visible)
    }
}

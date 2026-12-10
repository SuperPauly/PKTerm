package com.example.feature.terminal

import com.example.core.contracts.SurfaceKind
import com.example.core.runtime.buildAppContributions
import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalPluginTest {
    @Test
    fun `registers terminal surface`() {
        val registry = buildAppContributions(listOf(TerminalPlugin))

        assertEquals(listOf(SurfaceKind.TERMINAL), registry.panes(SurfaceKind.TERMINAL).map { it.kind })
        assertEquals("Terminal", registry.panes(SurfaceKind.TERMINAL).single().title)
    }
}

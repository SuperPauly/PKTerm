package com.example.feature.workspace

import com.example.core.contracts.SurfaceKind
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceReducerTest {
    private val all = listOf(SurfaceKind.TERMINAL, SurfaceKind.EDITOR, SurfaceKind.GIT_REVIEW, SurfaceKind.WEB_PREVIEW)
    private val pinned = listOf(SurfaceKind.TERMINAL)

    private fun reduceAll(state: WorkspaceState, vararg events: WorkspaceEvent): WorkspaceState =
        events.fold(state) { s, e -> WorkspaceReducer.reduce(s, e).state }

    private fun ready(widthDp: Int): WorkspaceState = reduceAll(
        WorkspaceState(),
        WorkspaceEvent.SurfacesChanged(all, pinned),
        WorkspaceEvent.WidthChanged(widthDp),
    )

    @Test
    fun `width buckets split at 600 and 840 dp`() {
        assertEquals(WidthClass.COMPACT, ready(599).widthClass)
        assertEquals(WidthClass.MEDIUM, ready(600).widthClass)
        assertEquals(WidthClass.MEDIUM, ready(839).widthClass)
        assertEquals(WidthClass.EXPANDED, ready(840).widthClass)
    }

    @Test
    fun `phone shows one pane, foldable two, tablet three`() {
        assertEquals(1, ready(400).visible.size)
        assertEquals(2, ready(700).visible.size)
        assertEquals(3, ready(1000).visible.size)
    }

    @Test
    fun `focus moves surface to front of visible panes`() {
        val state = reduceAll(ready(700), WorkspaceEvent.Focus(SurfaceKind.GIT_REVIEW))

        assertEquals(listOf(SurfaceKind.GIT_REVIEW, SurfaceKind.TERMINAL), state.visible)
    }

    @Test
    fun `focus on unregistered surface is ignored`() {
        val before = ready(700)

        assertEquals(before, reduceAll(before, WorkspaceEvent.Focus(SurfaceKind.VAULT)))
    }

    @Test
    fun `registry change drops stale focus and falls back to first surface`() {
        val focused = reduceAll(ready(700), WorkspaceEvent.Focus(SurfaceKind.WEB_PREVIEW))
        val state = reduceAll(focused, WorkspaceEvent.SurfacesChanged(listOf(SurfaceKind.EDITOR), emptyList()))

        assertEquals(SurfaceKind.EDITOR, state.focused)
        assertEquals(listOf(SurfaceKind.EDITOR), state.visible)
    }

    @Test
    fun `registry change keeps focus when still registered`() {
        val focused = reduceAll(ready(700), WorkspaceEvent.Focus(SurfaceKind.EDITOR))
        val state = reduceAll(focused, WorkspaceEvent.SurfacesChanged(all, pinned))

        assertEquals(SurfaceKind.EDITOR, state.focused)
    }

    @Test
    fun `artifact bar pins survive every width change`() {
        listOf(300, 700, 1200).forEach { assertEquals(pinned, ready(it).pinned) }
    }

    @Test
    fun `negative width clamps to compact and no transition emits effects`() {
        val transition = WorkspaceReducer.reduce(ready(700), WorkspaceEvent.WidthChanged(-5))

        assertEquals(0, transition.state.widthDp)
        assertEquals(WidthClass.COMPACT, transition.state.widthClass)
        assertEquals(emptyList<Nothing>(), transition.effects)
    }
}

package com.example.feature.workspace

import com.example.core.runtime.Transition
import com.example.core.runtime.only

object WorkspaceReducer {
    fun reduce(state: WorkspaceState, event: WorkspaceEvent): Transition<WorkspaceState, Nothing> = when (event) {
        is WorkspaceEvent.WidthChanged -> state.copy(widthDp = event.widthDp.coerceAtLeast(0)).only()
        is WorkspaceEvent.SurfacesChanged -> {
            val surfaces = event.surfaces.distinct()
            state.copy(
                surfaces = surfaces,
                pinned = event.pinned.distinct(),
                focused = state.focused.takeIf { it in surfaces } ?: surfaces.firstOrNull(),
            ).only()
        }
        is WorkspaceEvent.Focus -> if (event.kind in state.surfaces) state.copy(focused = event.kind).only() else state.only()
    }
}

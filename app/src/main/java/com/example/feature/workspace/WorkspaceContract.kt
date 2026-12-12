package com.example.feature.workspace

import com.example.core.contracts.SurfaceKind

private const val EXPANDED_PANES = 3

/** Material window width buckets; pane count is 1 on phones, 2 on foldables, 3 on tablets. */
enum class WidthClass(val paneCount: Int) {
    COMPACT(1),
    MEDIUM(2),
    EXPANDED(EXPANDED_PANES),
    ;

    companion object {
        const val MEDIUM_MIN_DP = 600
        const val EXPANDED_MIN_DP = 840

        fun of(widthDp: Int): WidthClass = when {
            widthDp >= EXPANDED_MIN_DP -> EXPANDED
            widthDp >= MEDIUM_MIN_DP -> MEDIUM
            else -> COMPACT
        }
    }
}

/** Holds surface kinds only, never sessions, so pane or machine switches cannot close streams. */
data class WorkspaceState(
    val widthDp: Int = 0,
    val surfaces: List<SurfaceKind> = emptyList(),
    val pinned: List<SurfaceKind> = emptyList(),
    val focused: SurfaceKind? = null,
) {
    val widthClass: WidthClass get() = WidthClass.of(widthDp)
    val visible: List<SurfaceKind>
        get() = (listOfNotNull(focused) + surfaces.filter { it != focused }).take(widthClass.paneCount)
}

sealed interface WorkspaceEvent {
    data class WidthChanged(val widthDp: Int) : WorkspaceEvent
    data class SurfacesChanged(val surfaces: List<SurfaceKind>, val pinned: List<SurfaceKind>) : WorkspaceEvent
    data class Focus(val kind: SurfaceKind) : WorkspaceEvent
}

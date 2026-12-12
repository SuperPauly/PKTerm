package com.example.feature.workspace

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.core.contracts.SurfaceKind

/** Pinned-surface chip bar above 1..3 side-by-side panes. Pane content comes from the [pane] slot. */
@Composable
fun WorkspaceScreen(
    state: WorkspaceState,
    onFocus: (SurfaceKind) -> Unit,
    modifier: Modifier = Modifier,
    pane: @Composable (SurfaceKind) -> Unit,
) {
    Column(modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp)) {
            state.pinned.forEach { kind ->
                FilterChip(
                    selected = kind == state.focused,
                    onClick = { onFocus(kind) },
                    label = { Text(kind.name) },
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
        }
        Row(Modifier.fillMaxSize()) {
            state.visible.forEach { kind ->
                // key keeps each pane's composition (and its session stream) stable across reorders
                key(kind) {
                    Column(Modifier.weight(1f).fillMaxHeight()) { pane(kind) }
                }
            }
        }
    }
}

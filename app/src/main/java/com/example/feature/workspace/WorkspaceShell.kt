package com.example.feature.workspace

import com.example.core.runtime.AppRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Seeds the pure reducer from the registry. The reducer emits no effects, so there is nothing else to run. */
class WorkspaceShell(registry: AppRegistry) {
    private val mutableState = MutableStateFlow(WorkspaceState())
    val state: StateFlow<WorkspaceState> = mutableState.asStateFlow()

    init {
        val specs = registry.features.flatMap { it.surfaces }
        dispatch(
            WorkspaceEvent.SurfacesChanged(
                surfaces = specs.map { it.kind },
                pinned = specs.filter { it.pinToArtifactBar }.map { it.kind },
            ),
        )
    }

    fun dispatch(event: WorkspaceEvent) {
        mutableState.update { WorkspaceReducer.reduce(it, event).state }
    }
}

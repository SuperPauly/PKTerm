package com.example.feature.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.ui.components.ModifierStateMachine

/** Compose-observable mirror of [ModifierStateMachine]; call [sync] after every machine mutation. */
internal class TerminalModifierLatches(val machine: ModifierStateMachine = ModifierStateMachine()) {
    var ctrl by mutableStateOf(machine.ctrlState)
        private set
    var alt by mutableStateOf(machine.altState)
        private set
    var shift by mutableStateOf(machine.shiftState)
        private set

    fun sync() {
        ctrl = machine.ctrlState
        alt = machine.altState
        shift = machine.shiftState
    }
}

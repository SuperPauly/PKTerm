package com.example.feature.terminal

data class TerminalState(val hasTabs: Boolean? = null)

sealed interface TerminalEvent {
    data class TabsAvailable(val available: Boolean) : TerminalEvent
}

sealed interface TerminalEffect {
    data object OpenSavedSessions : TerminalEffect
}

data class TerminalTransition(val state: TerminalState, val effect: TerminalEffect? = null)

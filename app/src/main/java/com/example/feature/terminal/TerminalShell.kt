package com.example.feature.terminal

class TerminalShell {
    private var state = TerminalState()

    fun dispatch(event: TerminalEvent, openSavedSessions: () -> Unit) {
        val transition = TerminalReducer.reduce(state, event)
        state = transition.state
        when (transition.effect) {
            TerminalEffect.OpenSavedSessions -> openSavedSessions()
            null -> Unit
        }
    }
}

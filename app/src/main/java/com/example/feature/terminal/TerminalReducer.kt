package com.example.feature.terminal

object TerminalReducer {
    fun reduce(state: TerminalState, event: TerminalEvent): TerminalTransition = when (event) {
        is TerminalEvent.TabsAvailable -> TerminalTransition(
            state = TerminalState(event.available),
            effect = TerminalEffect.OpenSavedSessions.takeIf { !event.available && state.hasTabs != false },
        )
    }
}

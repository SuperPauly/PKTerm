package com.example.feature.palette

object PaletteReducer {
    fun reduce(state: PaletteState, event: PaletteEvent): PaletteTransition = when (event) {
        is PaletteEvent.Search -> PaletteTransition(state.copy(query = event.query))
        is PaletteEvent.Chord -> {
            val chord = normalizeChord(event.chord)
            val command = state.commands.firstOrNull {
                it.isAvailable(state.scopes) && it.shortcutChord?.let(::normalizeChord) == chord
            }
            PaletteTransition(state, command?.id)
        }
    }

    private fun normalizeChord(chord: String): String = chord.filterNot(Char::isWhitespace).lowercase()
}

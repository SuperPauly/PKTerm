package com.example.feature.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal class TerminalScrollbackSearchState {
    var query by mutableStateOf("")
    var regex by mutableStateOf(false)
    var ignoreCase by mutableStateOf(true)
    var matchIndex by mutableIntStateOf(0)
}

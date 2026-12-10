package com.example.feature.voice

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun VoiceScreen(
    state: VoiceState,
    onEvent: (VoiceEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(16.dp)) {
        TextField(
            value = state.draft,
            onValueChange = { onEvent(VoiceEvent.DraftText(it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Voice draft") },
        )
        Button(
            onClick = { onEvent(if (state.isListening) VoiceEvent.StopDictation else VoiceEvent.ToggleDictation) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.isListening) "Stop dictation" else "Start dictation")
        }
        Button(
            onClick = { onEvent(if (state.isSpeaking) VoiceEvent.StopSpeaking else VoiceEvent.SpeakDraft) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.isSpeaking) "Stop speaking" else "Speak draft")
        }
        state.statusMessage?.let { Text(it) }
    }
}

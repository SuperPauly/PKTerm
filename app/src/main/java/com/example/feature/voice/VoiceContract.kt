package com.example.feature.voice

data class VoiceState(
    val draft: String = "",
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val statusMessage: String? = null,
)

sealed interface VoiceEvent {
    data object ToggleDictation : VoiceEvent
    data object StopDictation : VoiceEvent
    data object SpeakDraft : VoiceEvent
    data object StopSpeaking : VoiceEvent
    data class DictationText(val text: String) : VoiceEvent
    data class DraftText(val text: String) : VoiceEvent
    data object SpeechFinished : VoiceEvent
    data class Failed(val message: String) : VoiceEvent
}

sealed interface VoiceEffect {
    data object StartDictation : VoiceEffect
    data object StopDictation : VoiceEffect
    data class Speak(val text: String) : VoiceEffect
    data object StopSpeaking : VoiceEffect
}

data class VoiceTransition(
    val state: VoiceState,
    val effects: List<VoiceEffect> = emptyList(),
)

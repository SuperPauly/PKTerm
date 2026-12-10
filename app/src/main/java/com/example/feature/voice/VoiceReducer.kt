package com.example.feature.voice

object VoiceReducer {
    fun reduce(state: VoiceState, event: VoiceEvent): VoiceTransition = when (event) {
        VoiceEvent.ToggleDictation -> if (state.isListening) {
            VoiceTransition(state.copy(isListening = false), listOf(VoiceEffect.StopDictation))
        } else {
            VoiceTransition(state.copy(isListening = true, statusMessage = null), listOf(VoiceEffect.StartDictation))
        }
        VoiceEvent.StopDictation -> VoiceTransition(
            state.copy(isListening = false),
            if (state.isListening) listOf(VoiceEffect.StopDictation) else emptyList(),
        )
        VoiceEvent.SpeakDraft -> if (state.draft.isBlank()) {
            VoiceTransition(state.copy(statusMessage = "Draft is empty to speak."))
        } else {
            VoiceTransition(state.copy(isSpeaking = true, statusMessage = null), listOf(VoiceEffect.Speak(state.draft)))
        }
        VoiceEvent.StopSpeaking -> VoiceTransition(
            state.copy(isSpeaking = false),
            if (state.isSpeaking) listOf(VoiceEffect.StopSpeaking) else emptyList(),
        )
        is VoiceEvent.DictationText -> VoiceTransition(state.copy(draft = state.draft + event.text))
        is VoiceEvent.DraftText -> VoiceTransition(state.copy(draft = event.text))
        VoiceEvent.SpeechFinished -> VoiceTransition(state.copy(isSpeaking = false))
        is VoiceEvent.Failed -> VoiceTransition(
            state.copy(isListening = false, isSpeaking = false, statusMessage = event.message),
        )
    }
}

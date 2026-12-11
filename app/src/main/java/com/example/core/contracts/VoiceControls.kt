package com.example.core.contracts

import kotlinx.coroutines.flow.StateFlow

interface VoiceControls {
    val isListening: StateFlow<Boolean>
    val isSpeaking: StateFlow<Boolean>

    fun startDictation(onPartialText: (String) -> Unit, onError: (Throwable) -> Unit = {})

    fun stopDictation()

    fun speak(text: String, onStart: () -> Unit = {}, onFinish: () -> Unit = {}, onError: (Throwable) -> Unit = {})

    fun stopSpeaking()
}

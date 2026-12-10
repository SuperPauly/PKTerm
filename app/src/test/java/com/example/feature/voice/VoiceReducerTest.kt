package com.example.feature.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceReducerTest {
    @Test
    fun `toggle dictation starts listening`() {
        val transition = VoiceReducer.reduce(VoiceState(), VoiceEvent.ToggleDictation)

        assertEquals(true, transition.state.isListening)
        assertEquals(VoiceEffect.StartDictation, transition.effects.single())
    }

    @Test
    fun `toggle dictation while listening stops listening`() {
        val transition = VoiceReducer.reduce(VoiceState(isListening = true), VoiceEvent.ToggleDictation)

        assertEquals(false, transition.state.isListening)
        assertEquals(VoiceEffect.StopDictation, transition.effects.single())
    }

    @Test
    fun `dictation text appends to draft`() {
        val transition = VoiceReducer.reduce(VoiceState(draft = "hello "), VoiceEvent.DictationText("world"))

        assertEquals("hello world", transition.state.draft)
        assertTrue(transition.effects.isEmpty())
    }

    @Test
    fun `draft text replaces existing draft`() {
        val transition = VoiceReducer.reduce(VoiceState(draft = "old"), VoiceEvent.DraftText("new"))

        assertEquals("new", transition.state.draft)
        assertTrue(transition.effects.isEmpty())
    }

    @Test
    fun `speak starts speaking and stores requested text`() {
        val transition = VoiceReducer.reduce(VoiceState(draft = "hello"), VoiceEvent.SpeakDraft)

        assertEquals(true, transition.state.isSpeaking)
        assertEquals(VoiceEffect.Speak("hello"), transition.effects.single())
    }
}

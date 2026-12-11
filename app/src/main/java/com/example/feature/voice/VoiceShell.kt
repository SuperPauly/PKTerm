package com.example.feature.voice

import android.content.Context
import com.example.core.contracts.SettingsStore
import com.example.core.contracts.VoiceControls
import com.example.speech.AudioStreamPlayer
import com.example.speech.SpeechEngineConfig
import com.example.speech.SpeechKit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VoiceShell(
    context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
) : VoiceControls {
    private val _config = MutableStateFlow(SpeechEngineConfig())
    val config: StateFlow<SpeechEngineConfig> = _config.asStateFlow()
    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()
    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val appContext = context.applicationContext
    private var speechKit = SpeechKit.create(appContext)
    private var closed = false
    private var dictationJob: Job? = null
    private var speechJob: Job? = null
    private var recorder = speechKit.createMicrophoneRecorder()
    private var player: AudioStreamPlayer? = null

    init {
        scope.launch {
            val acceleration = settings.read(VoicePlugin.accelerationMode)
            val cores = settings.read(VoicePlugin.cpuCorePreference)
            _config.value = SpeechEngineConfig(accelerationMode = acceleration, corePreference = cores)
        }
    }

    private fun recreateSpeechKit(config: SpeechEngineConfig) {
        stopSpeaking()
        recorder.stop()
        speechKit.close()
        speechKit = SpeechKit.create(appContext, config)
        recorder = speechKit.createMicrophoneRecorder()
        player = null
    }

    fun updateConfig(config: SpeechEngineConfig) {
        _config.value = config
        scope.launch {
            settings.write(VoicePlugin.accelerationMode, config.accelerationMode)
            settings.write(VoicePlugin.cpuCorePreference, config.corePreference)
        }
        stopDictation()
        stopSpeaking()
        recreateSpeechKit(config)
    }

    @Suppress("TooGenericExceptionCaught")
    override fun startDictation(onPartialText: (String) -> Unit, onError: (Throwable) -> Unit) {
        check(!closed) { "VoiceShell is closed" }
        if (_isListening.value) return
        dictationJob = scope.launch(Dispatchers.Default) {
            try {
                val recognizer = speechKit.createRecognizer()
                _isListening.value = true
                recognizer.startStreamingRecognition(recorder.recordStream()).collect { text ->
                    withContext(Dispatchers.Main) { onPartialText(text) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { onError(error) }
            } finally {
                recorder.stop()
                _isListening.value = false
            }
        }
    }

    override fun stopDictation() {
        recorder.stop()
        dictationJob?.cancel()
        dictationJob = null
        _isListening.value = false
    }

    @Suppress("TooGenericExceptionCaught")
    override fun speak(text: String, onStart: () -> Unit, onFinish: () -> Unit, onError: (Throwable) -> Unit) {
        check(!closed) { "VoiceShell is closed" }
        stopSpeaking()
        if (text.isBlank()) return
        speechJob = scope.launch(Dispatchers.Default) {
            try {
                val synthesizer = speechKit.createSynthesizer()
                val audio = player ?: speechKit.createAudioPlayer().also { player = it }
                _isSpeaking.value = true
                withContext(Dispatchers.Main) { onStart() }
                synthesizer.speakStream(text, audio)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { onError(error) }
            } finally {
                _isSpeaking.value = false
                withContext(Dispatchers.Main) { onFinish() }
            }
        }
    }

    override fun stopSpeaking() {
        speechJob?.cancel()
        speechJob = null
        player?.stop()
        player = null
        _isSpeaking.value = false
    }

    fun close() {
        if (closed) return
        closed = true
        stopDictation()
        stopSpeaking()
        speechKit.close()
    }
}

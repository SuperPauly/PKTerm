package com.example.ui.terminal

import android.content.Context
import android.util.Log
import com.example.speech.AccelerationMode
import com.example.speech.Asr4AllRecognizer
import com.example.speech.AudioStreamPlayer
import com.example.speech.CpuCorePreference
import com.example.speech.MicrophoneStreamRecorder
import com.example.speech.PhononSynthesizer
import com.example.speech.SpeechEngineConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * App-level coordinator for on-device LiteRT Speech AI (STT & TTS).
 * Manages engine lifecycle, persistent hardware acceleration preferences,
 * real-time microphone dictation streaming, and low-latency audio playback streaming.
 */
object TerminalSpeechManager {
    private const val TAG = "TerminalSpeechManager"
    private const val PREFS_NAME = "terminal_speech_preferences"
    private const val KEY_ACCELERATION_MODE = "acceleration_mode"
    private const val KEY_CPU_CORES = "cpu_core_preference"

    private var appContext: Context? = null

    private val _configFlow = MutableStateFlow(SpeechEngineConfig())
    val configFlow: StateFlow<SpeechEngineConfig> = _configFlow.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private var recognizer: Asr4AllRecognizer? = null
    private var synthesizer: PhononSynthesizer? = null
    private var audioPlayer: AudioStreamPlayer? = null
    private var micRecorder: MicrophoneStreamRecorder? = null

    private var dictationJob: Job? = null
    private var speakJob: Job? = null

    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app

        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val modeStr = prefs.getString(KEY_ACCELERATION_MODE, AccelerationMode.AUTO.name)
        val coreStr = prefs.getString(KEY_CPU_CORES, CpuCorePreference.AUTO.name)

        val mode = runCatching { AccelerationMode.valueOf(modeStr ?: "") }.getOrDefault(AccelerationMode.AUTO)
        val cores = runCatching { CpuCorePreference.valueOf(coreStr ?: "") }.getOrDefault(CpuCorePreference.AUTO)

        _configFlow.value = SpeechEngineConfig(
            accelerationMode = mode,
            corePreference = cores
        )
    }

    fun updateConfig(newConfig: SpeechEngineConfig) {
        val app = appContext ?: return
        _configFlow.value = newConfig

        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_ACCELERATION_MODE, newConfig.accelerationMode.name)
            .putString(KEY_CPU_CORES, newConfig.corePreference.name)
            .apply()

        // Invalidate active engine instances so they re-initialize with new hardware config on next use
        releaseEngines()
    }

    private fun ensureRecognizer(): Asr4AllRecognizer {
        val ctx = appContext ?: throw IllegalStateException("TerminalSpeechManager not initialized")
        val rec = recognizer
        if (rec != null) return rec

        val newRec = Asr4AllRecognizer(ctx, _configFlow.value)
        recognizer = newRec
        return newRec
    }

    private fun ensureSynthesizer(): PhononSynthesizer {
        val ctx = appContext ?: throw IllegalStateException("TerminalSpeechManager not initialized")
        val syn = synthesizer
        if (syn != null) return syn

        val newSyn = PhononSynthesizer(ctx, _configFlow.value)
        synthesizer = newSyn
        return newSyn
    }

    private fun ensureAudioPlayer(): AudioStreamPlayer {
        val player = audioPlayer
        if (player != null) return player
        val newPlayer = AudioStreamPlayer(sampleRate = PhononSynthesizer.SAMPLE_RATE)
        audioPlayer = newPlayer
        return newPlayer
    }

    /**
     * Starts streaming microphone audio into Asr4AllRecognizer.
     * Emits text deltas continuously as the user speaks.
     */
    fun startStreamingDictation(
        scope: CoroutineScope,
        onPartialDelta: (String) -> Unit,
        onError: (Throwable) -> Unit = {}
    ) {
        if (_isListening.value) return
        val recorder = MicrophoneStreamRecorder()
        micRecorder = recorder

        dictationJob = scope.launch(Dispatchers.Default) {
            try {
                val rec = ensureRecognizer()
                _isListening.value = true
                Log.i(TAG, "Starting streaming speech recognition...")

                rec.startStreamingRecognition(recorder.recordStream())
                    .collect { delta ->
                        withContext(Dispatchers.Main) {
                            onPartialDelta(delta)
                        }
                    }
            } catch (c: CancellationException) {
                Log.d(TAG, "Streaming dictation cancelled")
            } catch (t: Throwable) {
                Log.e(TAG, "Streaming dictation error", t)
                withContext(Dispatchers.Main) {
                    onError(t)
                }
            } finally {
                withContext(Dispatchers.Main) {
                    _isListening.value = false
                }
                recorder.stop()
                micRecorder = null
            }
        }
    }

    /**
     * Stops the active streaming dictation.
     */
    fun stopDictation() {
        micRecorder?.stop()
        dictationJob?.cancel()
        dictationJob = null
        _isListening.value = false
    }

    /**
     * Synthesizes and streams 24 kHz float32 PCM audio directly to the speaker in real-time.
     */
    fun speakStreamingText(
        text: String,
        scope: CoroutineScope,
        onStart: () -> Unit = {},
        onFinish: () -> Unit = {},
        onError: (Throwable) -> Unit = {}
    ) {
        stopSpeaking()
        if (text.isBlank()) return

        speakJob = scope.launch(Dispatchers.Default) {
            try {
                val syn = ensureSynthesizer()
                val player = ensureAudioPlayer()
                _isSpeaking.value = true
                withContext(Dispatchers.Main) { onStart() }

                syn.speakStream(text, player)
            } catch (c: CancellationException) {
                Log.d(TAG, "Streaming TTS cancelled")
            } catch (t: Throwable) {
                Log.e(TAG, "Streaming TTS error", t)
                withContext(Dispatchers.Main) { onError(t) }
            } finally {
                withContext(Dispatchers.Main) {
                    _isSpeaking.value = false
                    onFinish()
                }
            }
        }
    }

    /**
     * Stops any currently playing streaming TTS audio.
     */
    fun stopSpeaking() {
        speakJob?.cancel()
        speakJob = null
        audioPlayer?.stop()
        _isSpeaking.value = false
    }

    private fun releaseEngines() {
        stopDictation()
        stopSpeaking()
        recognizer?.close()
        recognizer = null
        synthesizer?.close()
        synthesizer = null
        audioPlayer?.close()
        audioPlayer = null
    }
}

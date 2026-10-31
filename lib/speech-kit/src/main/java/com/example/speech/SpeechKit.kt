package com.example.speech

import android.content.Context
import java.io.Closeable

/**
 * Small lifecycle-aware entry point for the bundled on-device STT and TTS engines.
 * Model interpreters are created lazily, so constructing the kit does not allocate model memory.
 */
class SpeechKit private constructor(
    context: Context,
    private val config: SpeechEngineConfig
) : Closeable {
    companion object {
        @JvmStatic
        fun create(context: Context, config: SpeechEngineConfig = SpeechEngineConfig()): SpeechKit =
            SpeechKit(context.applicationContext, config)
    }

    private val appContext = context.applicationContext
    private var recognizer: Asr4AllRecognizer? = null
    private var synthesizer: PhononSynthesizer? = null
    private var player: AudioStreamPlayer? = null

    @Synchronized
    fun createRecognizer(): Asr4AllRecognizer = recognizer ?: Asr4AllRecognizer(appContext, config).also {
        recognizer = it
    }

    @Synchronized
    fun createSynthesizer(): PhononSynthesizer = synthesizer ?: PhononSynthesizer(appContext, config).also {
        synthesizer = it
    }

    fun createMicrophoneRecorder(
        sampleRate: Int = Asr4AllRecognizer.SAMPLE_RATE,
        chunkSamples: Int = MicrophoneStreamRecorder.DEFAULT_CHUNK_SAMPLES
    ): MicrophoneStreamRecorder = MicrophoneStreamRecorder(sampleRate, chunkSamples)

    @Synchronized
    fun createAudioPlayer(sampleRate: Int = PhononSynthesizer.SAMPLE_RATE): AudioStreamPlayer =
        player ?: AudioStreamPlayer(sampleRate).also { player = it }

    @Synchronized
    override fun close() {
        player?.close()
        player = null
        recognizer?.close()
        recognizer = null
        synthesizer?.close()
        synthesizer = null
    }
}

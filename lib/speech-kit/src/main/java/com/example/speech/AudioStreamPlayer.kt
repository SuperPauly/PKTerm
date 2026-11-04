package com.example.speech

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Low-latency audio player streaming 24 kHz mono Float32 PCM audio directly to the speaker.
 * Matched to Phonon-40M Mimi decoder output (24,000 Hz, mono, float32 [-1.0, 1.0]).
 */
class AudioStreamPlayer(
    val sampleRate: Int = 24000
) : AutoCloseable {

    companion object {
        private const val TAG = "AudioStreamPlayer"
    }

    private var audioTrack: AudioTrack? = null
    private var isPlaying = false

    init {
        initAudioTrack()
    }

    private fun initAudioTrack() {
        val minBufferSize = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        val bufferSize = maxOf(minBufferSize, sampleRate / 2 * 4) // ~500ms float buffer

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .build()

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    /**
     * Start the AudioTrack for streaming.
     */
    fun start() {
        if (audioTrack == null || audioTrack?.state != AudioTrack.STATE_INITIALIZED) {
            initAudioTrack()
        }
        audioTrack?.let {
            if (it.playState != AudioTrack.PLAYSTATE_PLAYING) {
                it.play()
                isPlaying = true
            }
        }
    }

    /**
     * Write a chunk of float32 PCM audio samples to the audio track.
     * @param pcm Chunk of float32 samples in range [-1.0, 1.0].
     * @param writeMode AudioTrack.WRITE_BLOCKING or WRITE_NON_BLOCKING.
     * @return Number of samples written.
     */
    suspend fun writeChunk(
        pcm: FloatArray,
        writeMode: Int = AudioTrack.WRITE_BLOCKING
    ): Int = withContext(Dispatchers.IO) {
        val track = audioTrack ?: return@withContext 0
        if (!isPlaying) {
            start()
        }
        track.write(pcm, 0, pcm.size, writeMode)
    }

    /**
     * Pause playback.
     */
    fun pause() {
        audioTrack?.let {
            if (it.playState == AudioTrack.PLAYSTATE_PLAYING) {
                it.pause()
            }
        }
        isPlaying = false
    }

    /**
     * Stop and flush the playback buffer.
     */
    fun stop() {
        audioTrack?.let {
            try {
                if (it.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    it.stop()
                }
                it.flush()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Error stopping audio track", e)
            }
            Unit
        }
        isPlaying = false
    }

    override fun close() {
        stop()
        audioTrack?.release()
        audioTrack = null
    }
}

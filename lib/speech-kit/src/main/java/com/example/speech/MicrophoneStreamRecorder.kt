package com.example.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

/**
 * Streaming microphone recorder yielding normalized Float32 PCM audio chunks at 16 kHz.
 * Matched to Asr4All streaming trunk requirements (16,000 Hz, mono, 1600 samples per chunk).
 */
class MicrophoneStreamRecorder(
    val sampleRate: Int = 16000,
    val chunkSamples: Int = 1600
) {
    companion object {
        private const val TAG = "MicrophoneStreamRecorder"
        const val DEFAULT_CHUNK_SAMPLES = 1600
    }

    private var audioRecord: AudioRecord? = null

    @Volatile
    private var isRecording = false

    /**
     * Start recording and emit Float32 PCM chunks of size [chunkSamples] via Kotlin Flow.
     * Audio is captured as 16-bit PCM and normalized to [-1.0f, 1.0f].
     */
    @SuppressLint("MissingPermission")
    fun recordStream(): Flow<FloatArray> = flow {
        val minBufferSize = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = maxOf(minBufferSize, chunkSamples * 4)

        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("Failed to initialize AudioRecord for 16 kHz mono")
        }

        audioRecord = record
        isRecording = true
        record.startRecording()

        val shortBuffer = ShortArray(chunkSamples)
        val floatBuffer = FloatArray(chunkSamples)

        try {
            while (isRecording && currentCoroutineContext().isActive) {
                var samplesRead = 0
                while (samplesRead < chunkSamples && isRecording && currentCoroutineContext().isActive) {
                    val read = record.read(
                        shortBuffer,
                        samplesRead,
                        chunkSamples - samplesRead
                    )
                    if (read < 0) {
                        Log.e(TAG, "AudioRecord read error: $read")
                        break
                    }
                    samplesRead += read
                }

                if (samplesRead == chunkSamples) {
                    for (i in 0 until chunkSamples) {
                        floatBuffer[i] = shortBuffer[i] / 32768.0f
                    }
                    emit(floatBuffer.copyOf())
                }
            }
        } finally {
            try {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
                record.release()
            } catch (e: Exception) {
                Log.w(TAG, "Error cleaning up AudioRecord", e)
            }
            audioRecord = null
            isRecording = false
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Signal to stop recording.
     */
    fun stop() {
        isRecording = false
    }
}

package com.example.ui.terminal

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Synthesizes and plays terminal Bell (`\u0007`) and terminal sound notifications directly
 * through the Android device speakers using [AudioTrack] with [AudioAttributes.USAGE_MEDIA]
 * and [AudioAttributes.CONTENT_TYPE_SONIFICATION], alongside optional haptic vibration.
 */
object TerminalSoundPlayer {

    private val audioScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private const val SAMPLE_RATE = 44100

    /**
     * Plays the terminal Bell (`BEL` / `\u0007`) out of the Android device speakers
     * and triggers haptic feedback according to user preferences in [TerminalNotificationManager].
     */
    fun onTerminalBell(context: Context?) {
        val config = if (context != null) {
            TerminalNotificationManager.getConfig(context)
        } else {
            TerminalNotificationConfig()
        }

        if (config.speakerBellEnabled) {
            playBellToneAsync(frequencyHz = config.bellFrequencyHz, durationMs = 120)
        }

        if (config.vibrateOnBell && context != null) {
            triggerVibration(context, durationMs = 45L)
        }
    }

    /**
     * Plays a two-tone melodic notification chime through the Android device speakers
     * when a terminal notification (OSC 9 / 99 / 777 / 52) with sound is triggered.
     */
    fun playNotificationChimeAsync() {
        audioScope.launch {
            playSynthesizedChord(
                firstFreqHz = 660.0,
                secondFreqHz = 880.0,
                durationMs = 210
            )
        }
    }

    /**
     * Plays a crisp synthesized bell tone out of the Android device speakers.
     */
    fun playBellToneAsync(frequencyHz: Int = 880, durationMs: Int = 120) {
        audioScope.launch {
            playSynthesizedBell(
                frequencyHz = frequencyHz.coerceIn(300, 2400).toDouble(),
                durationMs = durationMs.coerceIn(40, 500)
            )
        }
    }

    /**
     * Generates a clean harmonic bell waveform with an exponential decay envelope so there
     * are no clicks or pops on the device speaker.
     */
    internal fun synthesizeBellPcm(frequencyHz: Double, durationMs: Int, sampleRate: Int = SAMPLE_RATE): ShortArray {
        val totalSamples = (sampleRate * durationMs) / 1000
        val pcm = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            // Attack over first 5ms, smooth exponential decay afterwards
            val attack = (t / 0.005).coerceAtMost(1.0)
            val decay = exp(-t * 18.0)
            val fundamental = sin(2.0 * PI * frequencyHz * t)
            val overtone = 0.35 * sin(2.0 * PI * (frequencyHz * 2.0) * t)
            val sample = (fundamental + overtone) * 0.72 * attack * decay
            pcm[i] = (sample * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return pcm
    }

    private fun playSynthesizedBell(frequencyHz: Double, durationMs: Int) {
        try {
            val pcm = synthesizeBellPcm(frequencyHz, durationMs, SAMPLE_RATE)
            writePcmToSpeaker(pcm)
        } catch (_: Exception) {
            // Ignore audio hardware errors on headless/test environments
        }
    }

    private fun playSynthesizedChord(firstFreqHz: Double, secondFreqHz: Double, durationMs: Int) {
        try {
            val totalSamples = (SAMPLE_RATE * durationMs) / 1000
            val halfSamples = totalSamples / 2
            val pcm = ShortArray(totalSamples)
            for (i in 0 until totalSamples) {
                val freq = if (i < halfSamples) firstFreqHz else secondFreqHz
                val localIdx = if (i < halfSamples) i else (i - halfSamples)
                val t = localIdx.toDouble() / SAMPLE_RATE
                val attack = (t / 0.005).coerceAtMost(1.0)
                val decay = exp(-t * 14.0)
                val wave = sin(2.0 * PI * freq * t) + 0.25 * sin(2.0 * PI * freq * 2.0 * t)
                val sample = wave * 0.75 * attack * decay
                pcm[i] = (sample * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            writePcmToSpeaker(pcm)
        } catch (_: Exception) {
        }
    }

    private fun writePcmToSpeaker(pcm: ShortArray) {
        val byteCount = pcm.size * 2
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(byteCount)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        track.write(pcm, 0, pcm.size)
        track.play()
        val waitMs = ((pcm.size * 1000L) / SAMPLE_RATE) + 40L
        Thread.sleep(waitMs)
        runCatching {
            track.stop()
            track.release()
        }.let {}
    }

    fun triggerVibration(context: Context, durationMs: Long = 60L) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(durationMs)
                }
            }
        } catch (_: Exception) {
        }
    }
}
